package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.AuthActionToken;
import com.omnibid.enums.AuthActionTokenType;
import com.omnibid.repository.AuthActionTokenRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
public class OtpService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int OTP_BOUND = 1_000_000;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AuthActionTokenRepository authActionTokenRepository;
    private final AppProperties appProperties;
    private final Clock clock;
    private final TransactionTemplate requiresNewTxTemplate;
    private final byte[] hmacKeyBytes;

    public record IssuedOtp(String code, long ttlMinutes) {}

    private enum VerifyOutcome {
        VALID,
        INVALID_OR_EXPIRED
    }

    @Autowired
    public OtpService(
            AuthActionTokenRepository authActionTokenRepository,
            AppProperties appProperties,
            Clock clock,
            PlatformTransactionManager transactionManager
    ) {
        this.authActionTokenRepository = authActionTokenRepository;
        this.appProperties = appProperties;
        this.clock = clock;
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewTxTemplate = template;
        this.hmacKeyBytes = resolveHmacKey(appProperties);
    }

    public OtpService(
            AuthActionTokenRepository authActionTokenRepository,
            AppProperties appProperties,
            Clock clock,
            TransactionTemplate requiresNewTxTemplate
    ) {
        this.authActionTokenRepository = authActionTokenRepository;
        this.appProperties = appProperties;
        this.clock = clock;
        this.requiresNewTxTemplate = requiresNewTxTemplate;
        this.hmacKeyBytes = resolveHmacKey(appProperties);
    }

    @Transactional
    public IssuedOtp issue(Long userId, AuthActionTokenType tokenType) {
        return issue(userId, tokenType, true);
    }

    @Transactional
    public IssuedOtp issue(Long userId, AuthActionTokenType tokenType, boolean enforceRateLimit) {
        Instant now = clock.instant();
        AppProperties.Otp otpProps = appProperties.getOtp();

        if (enforceRateLimit) {
            enforceIssueLimits(userId, tokenType, now, otpProps);
        }

        authActionTokenRepository.revokeAllActiveByUserIdAndTokenType(userId, tokenType, now);

        String code = String.format("%06d", SECURE_RANDOM.nextInt(OTP_BOUND));
        String tokenHash = computeHmac(userId, tokenType, code);
        Duration ttl = otpProps.getTtlMinutes();
        long ttlMinutes = Math.max(1L, ttl.toMinutes());

        AuthActionToken token = AuthActionToken.builder()
                .userId(userId)
                .tokenType(tokenType)
                .tokenHash(tokenHash)
                .attemptCount(0)
                .expiresAt(now.plus(ttl))
                .build();
        authActionTokenRepository.save(token);

        return new IssuedOtp(code, ttlMinutes);
    }

    public void verifyAndConsume(Long userId, AuthActionTokenType tokenType, String code) {
        if (userId == null || !StringUtils.hasText(code)) {
            throw new BusinessException(ErrorCode.INVALID_OR_EXPIRED_OTP);
        }

        VerifyOutcome outcome = requiresNewTxTemplate.execute(status ->
                doVerifyAndConsumeLocked(userId, tokenType, code.trim())
        );

        if (outcome != VerifyOutcome.VALID) {
            throw new BusinessException(ErrorCode.INVALID_OR_EXPIRED_OTP);
        }
    }

    public String computeHmac(Long userId, AuthActionTokenType tokenType, String code) {
        String payload = userId + ":" + tokenType.name() + ":" + code;
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(hmacKeyBytes, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    private VerifyOutcome doVerifyAndConsumeLocked(Long userId, AuthActionTokenType tokenType, String code) {
        Instant now = clock.instant();
        Optional<AuthActionToken> activeOpt =
                authActionTokenRepository.findLatestActiveForUpdate(userId, tokenType.name());
        if (activeOpt.isEmpty()) {
            return VerifyOutcome.INVALID_OR_EXPIRED;
        }

        AuthActionToken token = activeOpt.get();
        if (token.isExpired(now)) {
            token.setRevokedAt(now);
            authActionTokenRepository.save(token);
            return VerifyOutcome.INVALID_OR_EXPIRED;
        }

        String candidateHash = computeHmac(userId, tokenType, code);
        boolean matches = MessageDigest.isEqual(
                token.getTokenHash().getBytes(StandardCharsets.UTF_8),
                candidateHash.getBytes(StandardCharsets.UTF_8)
        );

        if (!matches) {
            int nextAttempts = token.getAttemptCount() + 1;
            token.setAttemptCount(nextAttempts);
            if (nextAttempts >= Math.max(1, appProperties.getOtp().getMaxAttempts())) {
                token.setRevokedAt(now);
            }
            authActionTokenRepository.save(token);
            return VerifyOutcome.INVALID_OR_EXPIRED;
        }

        token.setUsedAt(now);
        authActionTokenRepository.save(token);
        return VerifyOutcome.VALID;
    }

    private void enforceIssueLimits(Long userId, AuthActionTokenType tokenType, Instant now, AppProperties.Otp otpProps) {
        Duration cooldown = otpProps.getResendCooldownSeconds();
        authActionTokenRepository.findTopByUserIdAndTokenTypeOrderByIdDesc(userId, tokenType)
                .ifPresent(latest -> {
                    if (latest.getCreatedAt() != null) {
                        Instant nextAllowed = latest.getCreatedAt().plus(cooldown);
                        if (now.isBefore(nextAllowed)) {
                            long retryAfter = Math.max(1L, Duration.between(now, nextAllowed).toSeconds());
                            throw new BusinessException(
                                    ErrorCode.TOO_MANY_REQUESTS,
                                    "Vui lòng chờ trước khi yêu cầu gửi lại mã mới",
                                    Map.of("retryAfterSeconds", retryAfter)
                            );
                        }
                    }
                });

        int maxPerHour = Math.max(1, otpProps.getMaxPerHour());
        long sentLastHour = authActionTokenRepository.countByUserIdAndTokenTypeAndCreatedAtAfter(
                userId, tokenType, now.minus(Duration.ofHours(1))
        );
        if (sentLastHour >= maxPerHour) {
            throw new BusinessException(
                    ErrorCode.TOO_MANY_REQUESTS,
                    "Bạn đã yêu cầu quá nhiều mã trong 1 giờ qua. Vui lòng thử lại sau.",
                    Map.of("retryAfterSeconds", 3600L)
            );
        }
    }

    private static byte[] resolveHmacKey(AppProperties appProperties) {
        String configuredSecret = appProperties.getOtp().getHmacSecret();
        String mailMode = appProperties.getMail().getMode();
        if (StringUtils.hasText(configuredSecret)) {
            return configuredSecret.trim().getBytes(StandardCharsets.UTF_8);
        }
        if ("smtp".equalsIgnoreCase(mailMode)) {
            throw new IllegalStateException(
                    "OTP_HMAC_SECRET (app.otp.hmac-secret) must be configured when app.mail.mode=smtp"
            );
        }
        byte[] ephemeral = new byte[32];
        SECURE_RANDOM.nextBytes(ephemeral);
        log.warn("app.otp.hmac-secret is empty in mail.mode='{}'. Generated an ephemeral in-memory OTP HMAC key for this runtime session only.", mailMode);
        return ephemeral;
    }
}
