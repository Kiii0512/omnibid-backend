package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.RefreshToken;
import com.omnibid.entity.User;
import com.omnibid.repository.RefreshTokenRepository;
import com.omnibid.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final int TOKEN_BYTE_LENGTH = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final AppProperties appProperties;
    private final Clock clock;

    public record RotationResult(User user, String newRawRefreshToken) {}

    @Transactional
    public String issueNewFamily(Long userId) {
        String rawToken = generateOpaqueToken();
        String hash = hashToken(rawToken);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(appProperties.getSecurity().getRefreshToken().getExpirationDays());

        RefreshToken entity = RefreshToken.builder()
                .userId(userId)
                .familyId(UUID.randomUUID().toString())
                .tokenHash(hash)
                .expiresAt(expiresAt)
                .build();
        refreshTokenRepository.save(entity);
        return rawToken;
    }

    /**
     * Validates and rotates a refresh token atomically under PESSIMISTIC_WRITE.
     * Uses {@code noRollbackFor = BusinessException.class} so security revocations
     * (family revocation on reuse, expiration revocation, banned-user revocation)
     * commit cleanly without deadlocking against the held row lock.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public RotationResult rotate(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Refresh token không tồn tại hoặc đã hết hạn");
        }

        Instant now = clock.instant();
        String hash = hashToken(rawRefreshToken);

        RefreshToken existing = refreshTokenRepository.findByTokenHashForUpdate(hash)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "Refresh token không hợp lệ"));

        if (existing.isRevoked()) {
            log.warn("SECURITY WARNING: Refresh token reuse detected for userId={} familyId={}",
                    existing.getUserId(), existing.getFamilyId());
            refreshTokenRepository.revokeAllActiveByFamilyId(existing.getFamilyId(), now);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ, vui lòng đăng nhập lại");
        }

        if (existing.isExpired(now)) {
            existing.revoke(now, null);
            refreshTokenRepository.save(existing);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Refresh token đã hết hạn, vui lòng đăng nhập lại");
        }

        User user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "Tài khoản không tồn tại"));

        if (user.isBanned()) {
            refreshTokenRepository.revokeAllActiveByUserId(user.getId(), now);
            throw new BusinessException(ErrorCode.ACCOUNT_BANNED);
        }

        String newRawToken = generateOpaqueToken();
        String newHash = hashToken(newRawToken);
        Instant newExpiresAt = now.plus(appProperties.getSecurity().getRefreshToken().getExpirationDays());

        existing.revoke(now, newHash);
        refreshTokenRepository.save(existing);

        RefreshToken replacement = RefreshToken.builder()
                .userId(user.getId())
                .familyId(existing.getFamilyId())
                .tokenHash(newHash)
                .expiresAt(newExpiresAt)
                .build();
        refreshTokenRepository.save(replacement);

        return new RotationResult(user, newRawToken);
    }

    @Transactional
    public void revokeAllForUser(Long userId) {
        if (userId == null) {
            return;
        }
        refreshTokenRepository.revokeAllActiveByUserId(userId, clock.instant());
    }

    @Transactional
    public void revokeByRawTokenIfPresent(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            return;
        }
        String hash = hashToken(rawRefreshToken);
        refreshTokenRepository.findByTokenHashForUpdate(hash).ifPresent(token -> {
            if (!token.isRevoked()) {
                token.revoke(clock.instant(), null);
                refreshTokenRepository.save(token);
            }
        });
    }

    public static String generateOpaqueToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
