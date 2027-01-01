package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.notification.ReadAllNotificationsResponse;
import com.omnibid.dto.user.EmailPreferencesResponse;
import com.omnibid.dto.user.UpdateEmailPreferencesRequest;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.entity.UserEmailPreference;
import com.omnibid.enums.OptionalEmailType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserAuctionViewRepository;
import com.omnibid.repository.UserEmailPreferenceRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.WatchlistRepository;
import com.omnibid.service.impl.EmailPreferenceServiceImpl;
import com.omnibid.service.impl.NotificationServiceImpl;
import com.omnibid.test.DirectTransactionTemplate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailPreferenceAndNotificationReadAllTest {

    private static final Instant NOW = Instant.parse("2026-07-03T12:00:00Z");

    @Mock private UserEmailPreferenceRepository preferenceRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private EmailService emailService;
    @Mock private UserRepository userRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private BidRepository bidRepository;
    @Mock private UserAuctionViewRepository viewRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ProductRepository productRepository;
    @Mock private WatchlistRepository watchlistRepository;
    @Mock private NotificationService notificationService;

    @Test
    @DisplayName("EmailPreferenceService: mặc định true/true/true/false và upsert cập nhật đầy đủ")
    void emailPreferences_DefaultsAndUpsert() {
        EmailPreferenceServiceImpl service = new EmailPreferenceServiceImpl(preferenceRepository);
        when(preferenceRepository.findById(10L)).thenReturn(Optional.empty());

        EmailPreferencesResponse defaults = service.getMyPreferences(10L);
        assertThat(defaults.leaderEndingSoonEmail()).isTrue();
        assertThat(defaults.watchlistOpeningSoonEmail()).isTrue();
        assertThat(defaults.newReviewEmail()).isTrue();
        assertThat(defaults.savedSearchEmail()).isFalse();
        assertThat(service.isEnabled(10L, OptionalEmailType.SAVED_SEARCH_MATCH)).isFalse();
        assertThat(service.isEnabled(10L, OptionalEmailType.NEW_REVIEW)).isTrue();

        when(preferenceRepository.saveAndFlush(any(UserEmailPreference.class))).thenAnswer(inv -> inv.getArgument(0));
        EmailPreferencesResponse updated = service.updateMyPreferences(
                10L, new UpdateEmailPreferencesRequest(false, true, false, true)
        );
        assertThat(updated.leaderEndingSoonEmail()).isFalse();
        assertThat(updated.watchlistOpeningSoonEmail()).isTrue();
        assertThat(updated.newReviewEmail()).isFalse();
        assertThat(updated.savedSearchEmail()).isTrue();
    }

    @Test
    @DisplayName("OptionalEmailDispatcher tuân thủ cờ preference; email bắt buộc winnerPayment luôn gửi")
    void optionalEmailRespectsFlagsWhileMandatoryAlwaysSends() {
        EmailPreferenceServiceImpl prefService = new EmailPreferenceServiceImpl(preferenceRepository);
        UserEmailPreference disabledAll = UserEmailPreference.builder()
                .userId(10L)
                .leaderEndingSoonEmail(false)
                .watchlistOpeningSoonEmail(false)
                .newReviewEmail(false)
                .savedSearchEmail(false)
                .build();
        when(preferenceRepository.findById(10L)).thenReturn(Optional.of(disabledAll));

        OptionalEmailDispatcher dispatcher = new OptionalEmailDispatcher(
                prefService, emailService, userRepository, new AfterCommitExecutor(), new AppProperties()
        );
        dispatcher.dispatchNewReview(10L, 1L, "Seller", 5, "Nice");
        verify(emailService, never()).sendNewReviewEmail(any());

        // Mandatory winner payment email ignores preferences
        AuctionAlertService alertService = new AuctionAlertService(
                new DirectTransactionTemplate(), auctionRepository, bidRepository, viewRepository,
                orderRepository, productRepository, userRepository, watchlistRepository,
                notificationService, emailService, dispatcher, new AfterCommitExecutor(),
                new AppProperties(), Clock.fixed(NOW, ZoneOffset.UTC)
        );
        Order order = Order.builder()
                .id(99L).buyerId(10L).productId(5L).status(OrderStatus.PENDING_PAYMENT)
                .finalPrice(BigDecimal.valueOf(2_000_000)).paymentDeadline(NOW.plusSeconds(7200)).build();
        when(orderRepository.findById(99L)).thenReturn(Optional.of(order));
        when(userRepository.findById(10L)).thenReturn(Optional.of(
                User.builder().id(10L).fullName("Buyer").email("b@omnibid.local").status(UserStatus.ACTIVE).build()
        ));
        when(productRepository.findById(5L)).thenReturn(Optional.of(Product.builder().id(5L).title("Item").build()));
        when(emailService.sendWinnerPaymentEmail(any())).thenReturn(true);

        alertService.dispatchWinnerPaymentEmail(99L);
        verify(emailService, times(1)).sendWinnerPaymentEmail(any());
    }

    @Test
    @DisplayName("NotificationService.markAllAsRead: chạy 1 lệnh atomic trả updatedCount")
    void markAllAsRead_ReturnsUpdatedCount() {
        NotificationServiceImpl service = new NotificationServiceImpl(notificationRepository, eventPublisher);
        when(notificationRepository.markAllAsReadByUserId(10L)).thenReturn(7);

        ReadAllNotificationsResponse res = service.markAllAsRead(10L);

        assertThat(res.updatedCount()).isEqualTo(7);
        verify(notificationRepository, times(1)).markAllAsReadByUserId(10L);
    }
}
