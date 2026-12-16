package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class RefreshTokenCookieHelper {

    private final AppProperties appProperties;

    public ResponseCookie buildRefreshCookie(String rawRefreshToken) {
        AppProperties.Security.Cookie cookieProps = appProperties.getSecurity().getCookie();
        Duration maxAge = appProperties.getSecurity().getRefreshToken().getExpirationDays();

        return ResponseCookie.from(cookieProps.getName(), rawRefreshToken)
                .httpOnly(true)
                .secure(cookieProps.isSecure())
                .sameSite(cookieProps.getSameSite())
                .path(cookieProps.getPath())
                .maxAge(maxAge)
                .build();
    }

    public ResponseCookie buildClearCookie() {
        AppProperties.Security.Cookie cookieProps = appProperties.getSecurity().getCookie();

        return ResponseCookie.from(cookieProps.getName(), "")
                .httpOnly(true)
                .secure(cookieProps.isSecure())
                .sameSite(cookieProps.getSameSite())
                .path(cookieProps.getPath())
                .maxAge(0)
                .build();
    }

    public Optional<String> extractRefreshToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        String cookieName = appProperties.getSecurity().getCookie().getName();
        return Arrays.stream(cookies)
                .filter(c -> cookieName.equals(c.getName()))
                .map(Cookie::getValue)
                .filter(StringUtils::hasText)
                .findFirst();
    }

    /**
     * CSRF protection for cookie-authenticated endpoints (such as POST /api/v1/auth/refresh):
     * validates Origin (or Referer fallback) against configured CORS allowed origins whenever
     * a browser sends either header.
     */
    public void validateOrigin(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        String candidate = null;
        if (StringUtils.hasText(origin)) {
            candidate = normalizeOrigin(origin);
        } else {
            String referer = request.getHeader("Referer");
            if (StringUtils.hasText(referer)) {
                candidate = normalizeOrigin(referer);
            }
        }

        if (candidate == null) {
            return;
        }

        List<String> allowedOrigins = Arrays.stream(appProperties.getCors().getAllowedOrigins().split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .map(this::normalizeOrigin)
                .toList();

        if (!allowedOrigins.contains(candidate)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Yêu cầu cross-origin không hợp lệ");
        }
    }

    private String normalizeOrigin(String raw) {
        try {
            URI uri = URI.create(raw.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return raw.trim();
            }
            int port = uri.getPort();
            boolean defaultPort = (port == -1)
                    || ("http".equalsIgnoreCase(uri.getScheme()) && port == 80)
                    || ("https".equalsIgnoreCase(uri.getScheme()) && port == 443);
            return defaultPort
                    ? uri.getScheme().toLowerCase() + "://" + uri.getHost().toLowerCase()
                    : uri.getScheme().toLowerCase() + "://" + uri.getHost().toLowerCase() + ":" + port;
        } catch (IllegalArgumentException ex) {
            return raw.trim();
        }
    }
}
