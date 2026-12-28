package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class NimbusGoogleIdTokenVerifier implements GoogleIdTokenVerifier {

    private static final String GOOGLE_JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> VALID_ISSUERS = Set.of(
            "https://accounts.google.com",
            "accounts.google.com"
    );

    private final String googleClientId;
    private volatile JwtDecoder jwtDecoder;

    @Autowired
    public NimbusGoogleIdTokenVerifier(@Value("${google.client-id:}") String googleClientId) {
        this.googleClientId = googleClientId != null ? googleClientId.trim() : "";
    }

    NimbusGoogleIdTokenVerifier(String googleClientId, JwtDecoder jwtDecoder) {
        this.googleClientId = googleClientId != null ? googleClientId.trim() : "";
        this.jwtDecoder = jwtDecoder;
    }

    @Override
    public VerifiedGoogleUser verify(String idToken) {
        if (!StringUtils.hasText(googleClientId)) {
            throw new BusinessException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "Đăng nhập bằng Google chưa được cấu hình trên máy chủ"
            );
        }
        if (!StringUtils.hasText(idToken)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Google ID token không hợp lệ");
        }

        Jwt jwt;
        try {
            jwt = getOrCreateDecoder().decode(idToken.trim());
        } catch (JwtException ex) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Google ID token không hợp lệ hoặc đã hết hạn");
        }

        String issuer = jwt.getIssuer() != null ? jwt.getIssuer().toString() : jwt.getClaimAsString("iss");
        if (!StringUtils.hasText(issuer) || !VALID_ISSUERS.contains(issuer)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Google ID token có nguồn phát hành không hợp lệ");
        }

        List<String> audiences = jwt.getAudience();
        if (audiences == null || !audiences.contains(googleClientId)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Google ID token không khớp ứng dụng OmniBid");
        }

        String sub = jwt.getSubject();
        String email = jwt.getClaimAsString("email");
        Boolean emailVerified = jwt.getClaimAsBoolean("email_verified");

        if (!StringUtils.hasText(sub) || !StringUtils.hasText(email) || !Boolean.TRUE.equals(emailVerified)) {
            throw new BusinessException(
                    ErrorCode.UNAUTHORIZED,
                    "Tài khoản Google chưa xác minh email hoặc thiếu thông tin định danh"
            );
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        String nameClaim = jwt.getClaimAsString("name");
        String fullName = StringUtils.hasText(nameClaim)
                ? nameClaim.trim()
                : normalizedEmail.substring(0, normalizedEmail.indexOf('@'));

        String pictureClaim = jwt.getClaimAsString("picture");
        String pictureUrl = (StringUtils.hasText(pictureClaim) && pictureClaim.trim().startsWith("https://"))
                ? pictureClaim.trim()
                : null;

        return new VerifiedGoogleUser(sub.trim(), normalizedEmail, true, fullName, pictureUrl);
    }

    private JwtDecoder getOrCreateDecoder() {
        JwtDecoder current = this.jwtDecoder;
        if (current == null) {
            synchronized (this) {
                current = this.jwtDecoder;
                if (current == null) {
                    current = NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWKS_URI).build();
                    this.jwtDecoder = current;
                }
            }
        }
        return current;
    }
}
