package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.AuthActionToken;
import com.omnibid.enums.AuthActionTokenType;
import com.omnibid.repository.AuthActionTokenRepository;
import com.omnibid.test.DirectTransactionTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OtpServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");

    @Mock
    private AuthActionTokenRepository authActionTokenRepository;

    private AppProperties appProperties;
    private AtomicBoolean innerTxThrewException;
    private OtpService otpService;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getMail().setMode("log");
        appProperties.getOtp().setHmacSecret("test-otp-hmac-secret-key-for-unit-tests");
        appProperties.getOtp().setTtlMinutes(Duration.ofMinutes(10));
        appProperties.getOtp().setMaxAttempts(5);
        appProperties.getOtp().setResendCooldownSeconds(Duration.ofSeconds(60));
        appProperties.getOtp().setMaxPerHour(5);

        innerTxThrewException = new AtomicBoolean(false);
        DirectTransactionTemplate trackingTx = new DirectTransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                try {
                    return action.doInTransaction(mock(TransactionStatus.class));
                } catch (RuntimeException ex) {
                    innerTxThrewException.set(true);
                    throw ex;
                }
            }
        };

        otpService = new OtpService(
                authActionTokenRepository,
                appProperties,
                Clock.fixed(NOW, ZoneOffset.UTC),
                trackingTx
        );
    }

    @Test
    @DisplayName("HMAC-SHA256 gồm userId:tokenType:code để 2 user trùng mã 6 số vẫn cho hash khác nhau")
    void computeHmac_DiffersByUserIdAndTokenType() {
        String h1 = otpService.computeHmac(1L, AuthActionTokenType.EMAIL_VERIFY, "123456");
        String h2 = otpService.computeHmac(2L, AuthActionTokenType.EMAIL_VERIFY, "123456");
        String h3 = otpService.computeHmac(1L, AuthActionTokenType.PASSWORD_RESET, "123456");

        assertThat(h1).hasSize(64);
        assertThat(h1).isNotEqualTo(h2);
        assertThat(h1).isNotEqualTo(h3);
    }

    @Test
    @DisplayName("issue thu hồi mã cũ, lưu bản ghi mới dạng 6 chữ số đã băm HMAC")
    void issue_RevokesPreviousAndSavesHashed6DigitCode() {
        when(authActionTokenRepository.findTopByUserIdAndTokenTypeOrderByIdDesc(1L, AuthActionTokenType.EMAIL_VERIFY))
                .thenReturn(Optional.empty());
        when(authActionTokenRepository.countByUserIdAndTokenTypeAndCreatedAtAfter(eq(1L), eq(AuthActionTokenType.EMAIL_VERIFY), any()))
                .thenReturn(0L);

        OtpService.IssuedOtp issued = otpService.issue(1L, AuthActionTokenType.EMAIL_VERIFY, true);

        assertThat(issued.code()).matches("\\d{6}");
        assertThat(issued.ttlMinutes()).isEqualTo(10L);
        verify(authActionTokenRepository).revokeAllActiveByUserIdAndTokenType(1L, AuthActionTokenType.EMAIL_VERIFY, NOW);

        ArgumentCaptor<AuthActionToken> captor = ArgumentCaptor.forClass(AuthActionToken.class);
        verify(authActionTokenRepository).save(captor.capture());
        assertThat(captor.getValue().getTokenHash())
                .isEqualTo(otpService.computeHmac(1L, AuthActionTokenType.EMAIL_VERIFY, issued.code()));
        assertThat(captor.getValue().getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
    }

    @Test
    @DisplayName("issue chặn cooldown 60 giây trả 429 TOO_MANY_REQUESTS kèm retryAfterSeconds")
    void issue_WithinCooldown_Throws429() {
        AuthActionToken recent = AuthActionToken.builder()
                .id(1L).userId(1L).tokenType(AuthActionTokenType.EMAIL_VERIFY)
                .createdAt(NOW.minusSeconds(20))
                .build();
        when(authActionTokenRepository.findTopByUserIdAndTokenTypeOrderByIdDesc(1L, AuthActionTokenType.EMAIL_VERIFY))
                .thenReturn(Optional.of(recent));

        assertThatThrownBy(() -> otpService.issue(1L, AuthActionTokenType.EMAIL_VERIFY, true))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getCode()).isEqualTo(ErrorCode.TOO_MANY_REQUESTS);
                    assertThat(be.getDetails().get("retryAfterSeconds")).isEqualTo(40L);
                });
    }

    @Test
    @DisplayName("issue chặn quá 5 mã/giờ trả 429 TOO_MANY_REQUESTS")
    void issue_ExceedsHourlyLimit_Throws429() {
        when(authActionTokenRepository.findTopByUserIdAndTokenTypeOrderByIdDesc(1L, AuthActionTokenType.EMAIL_VERIFY))
                .thenReturn(Optional.empty());
        when(authActionTokenRepository.countByUserIdAndTokenTypeAndCreatedAtAfter(eq(1L), eq(AuthActionTokenType.EMAIL_VERIFY), any()))
                .thenReturn(5L);

        assertThatThrownBy(() -> otpService.issue(1L, AuthActionTokenType.EMAIL_VERIFY, true))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.TOO_MANY_REQUESTS);
    }

    @Test
    @DisplayName("verifyAndConsume sai 5 lần tự hủy token và KHÔNG ném ngoại lệ trong transaction con (chống rollback attempt_count)")
    void verifyAndConsume_WrongCode5Times_CommitsAttemptsAndRevokesOn5th() {
        String correctHash = otpService.computeHmac(1L, AuthActionTokenType.EMAIL_VERIFY, "999999");
        AuthActionToken token = AuthActionToken.builder()
                .id(10L)
                .userId(1L)
                .tokenType(AuthActionTokenType.EMAIL_VERIFY)
                .tokenHash(correctHash)
                .attemptCount(4)
                .expiresAt(NOW.plus(Duration.ofMinutes(5)))
                .build();

        when(authActionTokenRepository.findLatestActiveForUpdate(1L, "EMAIL_VERIFY"))
                .thenReturn(Optional.of(token));

        assertThatThrownBy(() -> otpService.verifyAndConsume(1L, AuthActionTokenType.EMAIL_VERIFY, "000000"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.INVALID_OR_EXPIRED_OTP);

        assertThat(innerTxThrewException.get()).isFalse();
        assertThat(token.getAttemptCount()).isEqualTo(5);
        assertThat(token.getRevokedAt()).isEqualTo(NOW);
        verify(authActionTokenRepository).save(token);
    }

    @Test
    @DisplayName("verifyAndConsume từ chối mã đã hết hạn và đánh dấu revokedAt")
    void verifyAndConsume_ExpiredToken_RevokesAndThrows400() {
        String correctHash = otpService.computeHmac(1L, AuthActionTokenType.PASSWORD_RESET, "123456");
        AuthActionToken expired = AuthActionToken.builder()
                .id(11L)
                .userId(1L)
                .tokenType(AuthActionTokenType.PASSWORD_RESET)
                .tokenHash(correctHash)
                .attemptCount(0)
                .expiresAt(NOW.minusSeconds(1))
                .build();

        when(authActionTokenRepository.findLatestActiveForUpdate(1L, "PASSWORD_RESET"))
                .thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> otpService.verifyAndConsume(1L, AuthActionTokenType.PASSWORD_RESET, "123456"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.INVALID_OR_EXPIRED_OTP);

        assertThat(innerTxThrewException.get()).isFalse();
        assertThat(expired.getRevokedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("Khởi tạo ở chế độ smtp mà thiếu app.otp.hmac-secret -> fail fast IllegalStateException")
    void constructor_SmtpModeWithoutSecret_FailsFast() {
        AppProperties smtpProps = new AppProperties();
        smtpProps.getMail().setMode("smtp");
        smtpProps.getOtp().setHmacSecret("");

        assertThatThrownBy(() -> new OtpService(
                authActionTokenRepository,
                smtpProps,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new DirectTransactionTemplate()
        )).isInstanceOf(IllegalStateException.class);
    }
}
