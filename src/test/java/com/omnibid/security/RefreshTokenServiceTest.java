package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.RefreshToken;
import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.RefreshTokenRepository;
import com.omnibid.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T05:00:00Z");

    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private UserRepository userRepository;

    private AppProperties appProperties;
    private RefreshTokenService refreshTokenService;
    private RefreshTokenCookieHelper cookieHelper;
    private User activeUser;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getSecurity().getRefreshToken().setExpirationDays(Duration.ofDays(7));
        appProperties.getSecurity().getCookie().setName("omnibid_refresh_token");
        appProperties.getSecurity().getCookie().setSecure(true);
        appProperties.getSecurity().getCookie().setSameSite("Lax");
        appProperties.getSecurity().getCookie().setPath("/api/v1/auth");
        appProperties.getCors().setAllowedOrigins("http://localhost:3000,https://app.omnibid.com");

        refreshTokenService = new RefreshTokenService(
                refreshTokenRepository,
                userRepository,
                appProperties,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        cookieHelper = new RefreshTokenCookieHelper(appProperties);

        activeUser = User.builder()
                .id(10L)
                .email("buyer@example.com")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .tokenVersion(0)
                .build();
    }

    @Test
    @DisplayName("issueNewFamily lưu SHA-256 hash vào DB thay vì raw token")
    void issueNewFamily_StoresHashedToken() {
        String raw = refreshTokenService.issueNewFamily(10L);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(captor.capture());

        RefreshToken saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(10L);
        assertThat(saved.getTokenHash()).isEqualTo(RefreshTokenService.hashToken(raw));
        assertThat(saved.getTokenHash()).isNotEqualTo(raw);
        assertThat(saved.getTokenHash()).hasSize(64);
        assertThat(saved.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
    }

    @Test
    @DisplayName("rotate với token hợp lệ tạo token mới cùng family và thu hồi token cũ")
    void rotate_ValidToken_RotatesAndRevokesOld() {
        String raw = "raw-token-1";
        String hash = RefreshTokenService.hashToken(raw);
        RefreshToken existing = RefreshToken.builder()
                .id(1L)
                .userId(10L)
                .familyId("fam-1")
                .tokenHash(hash)
                .expiresAt(NOW.plus(Duration.ofDays(3)))
                .build();

        when(refreshTokenRepository.findByTokenHashForUpdate(hash)).thenReturn(Optional.of(existing));
        when(userRepository.findById(10L)).thenReturn(Optional.of(activeUser));

        RefreshTokenService.RotationResult result = refreshTokenService.rotate(raw);

        assertThat(result.user()).isEqualTo(activeUser);
        assertThat(result.newRawRefreshToken()).isNotBlank().isNotEqualTo(raw);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository, times(2)).save(captor.capture());
        List<RefreshToken> saved = captor.getAllValues();

        RefreshToken oldSaved = saved.get(0);
        RefreshToken newSaved = saved.get(1);
        assertThat(oldSaved.getRevokedAt()).isEqualTo(NOW);
        assertThat(oldSaved.getReplacedByHash()).isEqualTo(newSaved.getTokenHash());
        assertThat(newSaved.getFamilyId()).isEqualTo("fam-1");
        assertThat(newSaved.getRevokedAt()).isNull();
    }

    @Test
    @DisplayName("rotate phát hiện tái sử dụng token đã thu hồi -> thu hồi cả family và ném 401")
    void rotate_ReusedRevokedToken_RevokesWholeFamily() {
        String raw = "reused-token";
        String hash = RefreshTokenService.hashToken(raw);
        RefreshToken revoked = RefreshToken.builder()
                .id(2L)
                .userId(10L)
                .familyId("fam-reuse")
                .tokenHash(hash)
                .expiresAt(NOW.plus(Duration.ofDays(3)))
                .revokedAt(NOW.minusSeconds(60))
                .replacedByHash("next-hash")
                .build();

        when(refreshTokenRepository.findByTokenHashForUpdate(hash)).thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> refreshTokenService.rotate(raw))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);

        verify(refreshTokenRepository).revokeAllActiveByFamilyId("fam-reuse", NOW);
    }

    @Test
    @DisplayName("rotate từ chối refresh token đã hết hạn")
    void rotate_ExpiredToken_ThrowsUnauthorized() {
        String raw = "expired-token";
        String hash = RefreshTokenService.hashToken(raw);
        RefreshToken expired = RefreshToken.builder()
                .id(3L)
                .userId(10L)
                .familyId("fam-exp")
                .tokenHash(hash)
                .expiresAt(NOW.minusSeconds(1))
                .build();

        when(refreshTokenRepository.findByTokenHashForUpdate(hash)).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> refreshTokenService.rotate(raw))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);

        verify(refreshTokenRepository).save(expired);
        assertThat(expired.isRevoked()).isTrue();
    }

    @Test
    @DisplayName("Cookie helper thiết lập HttpOnly/Secure/SameSite/Path và chặn cross-origin Origin")
    void cookieHelper_BuildsHttpOnlyCookieAndValidatesOrigin() {
        ResponseCookie cookie = cookieHelper.buildRefreshCookie("secret-token");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.isSecure()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(cookie.getPath()).isEqualTo("/api/v1/auth");
        assertThat(cookie.getMaxAge()).isEqualTo(Duration.ofDays(7));

        ResponseCookie clear = cookieHelper.buildClearCookie();
        assertThat(clear.isHttpOnly()).isTrue();
        assertThat(clear.getMaxAge()).isEqualTo(Duration.ZERO);

        MockHttpServletRequest allowedReq = new MockHttpServletRequest();
        allowedReq.addHeader("Origin", "http://localhost:3000");
        cookieHelper.validateOrigin(allowedReq);

        MockHttpServletRequest evilReq = new MockHttpServletRequest();
        evilReq.addHeader("Origin", "https://evil.example");
        assertThatThrownBy(() -> cookieHelper.validateOrigin(evilReq))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("revokeByRawTokenIfPresent thu hồi toàn bộ family_id của thiết bị hiện tại (kể cả khi token đã rotate/revoke) và không ảnh hưởng thiết bị khác")
    void revokeByRawTokenIfPresent_RevokesWholeFamilyOnly() {
        String rawDeviceA = "device-a-token";
        String hashDeviceA = RefreshTokenService.hashToken(rawDeviceA);
        RefreshToken tokenDeviceA = RefreshToken.builder()
                .id(11L)
                .userId(10L)
                .familyId("fam-device-a")
                .tokenHash(hashDeviceA)
                .expiresAt(NOW.plus(Duration.ofDays(5)))
                .revokedAt(NOW.minusSeconds(30))
                .replacedByHash("newer-hash-in-fam-a")
                .build();

        when(refreshTokenRepository.findByTokenHashForUpdate(hashDeviceA)).thenReturn(Optional.of(tokenDeviceA));

        refreshTokenService.revokeByRawTokenIfPresent(rawDeviceA);

        verify(refreshTokenRepository).findByTokenHashForUpdate(hashDeviceA);
        verify(refreshTokenRepository).revokeAllActiveByFamilyId("fam-device-a", NOW);
        verify(refreshTokenRepository, never()).revokeAllActiveByUserId(any(), any());
    }

    @Test
    @DisplayName("revokeByRawTokenIfPresent idempotent khi thiếu token hoặc token không tồn tại trong DB")
    void revokeByRawTokenIfPresent_MissingOrUnknownToken_NoOp() {
        refreshTokenService.revokeByRawTokenIfPresent(null);
        refreshTokenService.revokeByRawTokenIfPresent("   ");

        String unknownRaw = "unknown-token";
        String unknownHash = RefreshTokenService.hashToken(unknownRaw);
        when(refreshTokenRepository.findByTokenHashForUpdate(unknownHash)).thenReturn(Optional.empty());

        refreshTokenService.revokeByRawTokenIfPresent(unknownRaw);

        verify(refreshTokenRepository, times(1)).findByTokenHashForUpdate(unknownHash);
        verify(refreshTokenRepository, never()).revokeAllActiveByFamilyId(any(), any());
        verify(refreshTokenRepository, never()).revokeAllActiveByUserId(any(), any());
    }
}
