package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.strike.UserStrikeResponse;
import com.omnibid.entity.User;
import com.omnibid.entity.UserStrike;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.StrikeReasonCode;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.UserStrikeRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.RefreshTokenService;
import com.omnibid.service.impl.UserStrikeServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserStrikeServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final CurrentUser adminUser = new CurrentUser(9L, true);

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserStrikeRepository userStrikeRepository;
    @Mock
    private RefreshTokenService refreshTokenService;
    @Mock
    private NotificationService notificationService;
    @Mock
    private EmailService emailService;

    private UserStrikeServiceImpl strikeService;
    private User buyer;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getModeration().setMaxWarningsBeforeBan(3);
        strikeService = new UserStrikeServiceImpl(
                userRepository,
                userStrikeRepository,
                refreshTokenService,
                notificationService,
                emailService,
                new AfterCommitExecutor(),
                props,
                clock
        );

        buyer = User.builder()
                .id(4L)
                .fullName("Lê Minh Cường")
                .email("cuong@omnibid.local")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .warningCount(0)
                .build();
    }

    @Test
    @DisplayName("Leo thang cảnh báo: lần 1 -> lần 2 gửi ACCOUNT_WARNING; lần 3 tự động BANNED + thu hồi refresh_tokens + email")
    void recordAutoStrike_EscalatesFromWarning1To2ToAutoBanAt3() {
        when(userRepository.findById(4L)).thenReturn(Optional.of(buyer));
        when(userStrikeRepository.findByOrderIdAndReasonCode(anyLong(), any())).thenReturn(Optional.empty());
        when(userStrikeRepository.saveAndFlush(any(UserStrike.class))).thenAnswer(inv -> {
            UserStrike s = inv.getArgument(0);
            s.setId(s.getOrderId() * 10);
            return s;
        });

        // Strike 1
        when(userStrikeRepository.countByUserIdAndRevokedAtIsNull(4L)).thenReturn(1L);
        strikeService.recordAutoStrike(4L, 101L, 1L, StrikeReasonCode.UNPAID_ORDER_EXPIRED, "Đơn #101 quá hạn");
        verify(userRepository).updateWarningCount(4L, 1);
        verify(notificationService, times(1)).notify(eq(4L), eq(NotificationType.ACCOUNT_WARNING), anyString(), anyString(), eq("USER"), eq(4L));
        verify(emailService, times(1)).sendAccountWarningEmail(any());
        verify(userRepository, never()).banUserWithReason(any(), any(), any(), any());

        // Strike 2 (buyer cancelled order)
        when(userStrikeRepository.countByUserIdAndRevokedAtIsNull(4L)).thenReturn(2L);
        strikeService.recordAutoStrike(4L, 102L, 2L, StrikeReasonCode.BUYER_CANCELLED_ORDER, "Người mua hủy đơn #102");
        verify(userRepository).updateWarningCount(4L, 2);
        verify(notificationService, times(2)).notify(eq(4L), eq(NotificationType.ACCOUNT_WARNING), anyString(), anyString(), eq("USER"), eq(4L));
        verify(emailService, times(2)).sendAccountWarningEmail(any());
        verify(userRepository, never()).banUserWithReason(any(), any(), any(), any());

        // Strike 3 -> Auto-ban
        when(userStrikeRepository.countByUserIdAndRevokedAtIsNull(4L)).thenReturn(3L);
        strikeService.recordAutoStrike(4L, 103L, 3L, StrikeReasonCode.UNPAID_ORDER_EXPIRED, "Đơn #103 quá hạn");
        verify(userRepository).updateWarningCount(4L, 3);
        verify(userRepository).banUserWithReason(
                eq(4L),
                eq(UserStatus.BANNED),
                eq(NOW),
                contains("3/3")
        );
        verify(refreshTokenService).revokeAllForUser(4L);
        verify(notificationService).notify(eq(4L), eq(NotificationType.ACCOUNT_BANNED), anyString(), anyString(), eq("USER"), eq(4L));
        verify(emailService).sendAccountBannedEmail(any());
    }

    @Test
    @DisplayName("Idempotent theo (order_id, reason_code): gọi trùng đơn không tạo strike mới và không gửi lại thông báo")
    void recordAutoStrike_DuplicateOrderAndReason_IsIdempotent() {
        UserStrike existing = UserStrike.builder()
                .id(55L).userId(4L).orderId(101L).auctionId(1L)
                .reasonCode(StrikeReasonCode.UNPAID_ORDER_EXPIRED).build();
        when(userRepository.findById(4L)).thenReturn(Optional.of(buyer));
        when(userStrikeRepository.findByOrderIdAndReasonCode(101L, StrikeReasonCode.UNPAID_ORDER_EXPIRED))
                .thenReturn(Optional.of(existing));

        Optional<UserStrikeResponse> res = strikeService.recordAutoStrike(
                4L, 101L, 1L, StrikeReasonCode.UNPAID_ORDER_EXPIRED, "Trùng"
        );

        assertThat(res).isPresent();
        assertThat(res.get().id()).isEqualTo(55L);
        verify(userStrikeRepository, never()).saveAndFlush(any());
        verify(userRepository, never()).updateWarningCount(any(), anyInt());
        verify(notificationService, never()).notify(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Thu hồi strike làm giảm warning_count; thu hồi lần 2 -> 409 STRIKE_ALREADY_REVOKED")
    void revokeStrike_RecalculatesWarningCountAndRejectsDoubleRevoke() {
        UserStrike strike = UserStrike.builder()
                .id(77L).userId(4L).reasonCode(StrikeReasonCode.MANUAL_ADMIN).reasonDetail("Nhầm lẫn").build();
        when(userRepository.existsById(4L)).thenReturn(true);
        when(userStrikeRepository.findByIdAndUserId(77L, 4L)).thenReturn(Optional.of(strike));
        when(userStrikeRepository.save(any(UserStrike.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userStrikeRepository.countByUserIdAndRevokedAtIsNull(4L)).thenReturn(1L);

        UserStrikeResponse revoked = strikeService.revokeStrike(adminUser, 4L, 77L, "Xác minh lại không vi phạm");

        assertThat(revoked.revokedAt()).isEqualTo(NOW);
        assertThat(revoked.revokedBy()).isEqualTo(9L);
        assertThat(revoked.revokeReason()).isEqualTo("Xác minh lại không vi phạm");
        verify(userRepository).updateWarningCount(4L, 1);

        assertThatThrownBy(() -> strikeService.revokeStrike(adminUser, 4L, 77L, "Thu hồi lại"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.STRIKE_ALREADY_REVOKED);
    }

    @Test
    @DisplayName("Không phạt ADMIN (auto-strike bỏ qua, manual strike ném 409 CANNOT_STRIKE_ADMIN)")
    void adminUser_CannotReceiveStrikes() {
        User adminAccount = User.builder().id(9L).role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
        when(userRepository.findById(9L)).thenReturn(Optional.of(adminAccount));

        Optional<UserStrikeResponse> autoRes = strikeService.recordAutoStrike(
                9L, 200L, 5L, StrikeReasonCode.UNPAID_ORDER_EXPIRED, "test"
        );
        assertThat(autoRes).isEmpty();
        verify(userStrikeRepository, never()).saveAndFlush(any());

        assertThatThrownBy(() -> strikeService.addManualStrike(adminUser, 9L, "test"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CANNOT_STRIKE_ADMIN);
    }
}
