package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.auth.ForgotPasswordRequest;
import com.omnibid.dto.auth.GoogleLoginRequest;
import com.omnibid.dto.auth.LoginRequest;
import com.omnibid.dto.auth.LoginResponse;
import com.omnibid.dto.auth.RegisterRequest;
import com.omnibid.dto.auth.ResetPasswordRequest;
import com.omnibid.dto.auth.VerifyEmailRequest;
import com.omnibid.dto.user.UserProfileResponse;
import com.omnibid.entity.User;
import com.omnibid.entity.UserOAuthAccount;
import com.omnibid.enums.AuthActionTokenType;
import com.omnibid.enums.OAuthProvider;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.event.OtpEmailEvent;
import com.omnibid.repository.UserOAuthAccountRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.ForgotPasswordIpLimiter;
import com.omnibid.security.GoogleIdTokenVerifier;
import com.omnibid.security.JwtTokenProvider;
import com.omnibid.security.LoginAttemptLimiter;
import com.omnibid.security.OtpService;
import com.omnibid.security.RefreshTokenService;
import com.omnibid.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T02:00:00Z");

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserOAuthAccountRepository userOAuthAccountRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtTokenProvider jwtTokenProvider;
    @Mock
    private LoginAttemptLimiter loginAttemptLimiter;
    @Mock
    private ForgotPasswordIpLimiter forgotPasswordIpLimiter;
    @Mock
    private RefreshTokenService refreshTokenService;
    @Mock
    private GoogleIdTokenVerifier googleIdTokenVerifier;
    @Mock
    private OtpService otpService;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private AuthServiceImpl authService;
    private User sampleUser;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userRepository,
                userOAuthAccountRepository,
                passwordEncoder,
                jwtTokenProvider,
                loginAttemptLimiter,
                forgotPasswordIpLimiter,
                refreshTokenService,
                googleIdTokenVerifier,
                otpService,
                eventPublisher,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        sampleUser = User.builder()
                .id(1L)
                .fullName("John Doe")
                .email("john@example.com")
                .passwordHash("encodedPassword")
                .phoneNumber("0123456789")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .tokenVersion(0)
                .emailVerifiedAt(NOW)
                .createdAt(NOW)
                .build();
    }

    @Test
    void register_Success_ReturnsProfileWithoutTokenAndPublishesVerifyOtpEvent() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("John Doe")
                .email("John@Example.com")
                .password("Password1")
                .phoneNumber("0123456789")
                .build();

        User unverifiedSaved = User.builder()
                .id(1L)
                .fullName("John Doe")
                .email("john@example.com")
                .passwordHash("encodedPassword")
                .phoneNumber("0123456789")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .tokenVersion(0)
                .emailVerifiedAt(null)
                .createdAt(NOW)
                .build();

        when(userRepository.existsByEmail("john@example.com")).thenReturn(false);
        when(passwordEncoder.encode("Password1")).thenReturn("encodedPassword");
        when(userRepository.save(any(User.class))).thenReturn(unverifiedSaved);
        when(otpService.issue(1L, AuthActionTokenType.EMAIL_VERIFY, false))
                .thenReturn(new OtpService.IssuedOtp("123456", 10L));

        UserProfileResponse response = authService.register(request);

        assertNotNull(response);
        assertEquals(1L, response.id());
        assertEquals("john@example.com", response.email());
        assertEquals(UserRole.USER, response.role());
        assertFalse(response.emailVerified());
        assertTrue(response.hasPassword());
        verify(jwtTokenProvider, never()).issueToken(any(), any(), anyInt());

        ArgumentCaptor<OtpEmailEvent> eventCaptor = ArgumentCaptor.forClass(OtpEmailEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertEquals("john@example.com", eventCaptor.getValue().toEmail());
        assertEquals(AuthActionTokenType.EMAIL_VERIFY, eventCaptor.getValue().tokenType());
        assertEquals("123456", eventCaptor.getValue().code());
    }

    @Test
    @DisplayName("Đăng ký trùng email trả 400 VALIDATION_ERROR với details.fields.email")
    void register_DuplicateEmail_ThrowsValidationError() {
        RegisterRequest request = RegisterRequest.builder()
                .fullName("John Doe")
                .email("john@example.com")
                .password("Password1")
                .build();

        when(userRepository.existsByEmail("john@example.com")).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.register(request));
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getCode());
        assertNotNull(ex.getDetails());
        @SuppressWarnings("unchecked")
        Map<String, String> fields = (Map<String, String>) ex.getDetails().get("fields");
        assertTrue(fields.containsKey("email"));
    }

    @Test
    void login_Success_IssuesAccessAndRefreshTokens() {
        LoginRequest request = LoginRequest.builder()
                .email("john@example.com")
                .password("Password1")
                .build();
        Instant expiresAt = Instant.parse("2026-11-22T02:15:00Z");

        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.matches("Password1", "encodedPassword")).thenReturn(true);
        when(jwtTokenProvider.issueToken(1L, UserRole.USER, 0))
                .thenReturn(new JwtTokenProvider.IssuedToken("mockJwtToken", 900L, expiresAt));
        when(refreshTokenService.issueNewFamily(1L)).thenReturn("rawRefreshToken");

        AuthService.AuthSession session = authService.login(request, "127.0.0.1");
        LoginResponse response = session.response();

        assertNotNull(response);
        assertEquals("mockJwtToken", response.accessToken());
        assertEquals("Bearer", response.tokenType());
        assertEquals(900L, response.expiresIn());
        assertEquals(expiresAt, response.expiresAt());
        assertEquals(UserRole.USER, response.role());
        assertEquals(1L, response.user().id());
        assertTrue(response.user().emailVerified());
        assertTrue(response.user().hasPassword());
        assertEquals("rawRefreshToken", session.rawRefreshToken());
        verify(loginAttemptLimiter).checkAllowed("john@example.com", "127.0.0.1");
        verify(loginAttemptLimiter).recordSuccess("john@example.com", "127.0.0.1");
        verify(refreshTokenService).issueNewFamily(1L);
    }

    @Test
    @DisplayName("Login bằng mật khẩu trên tài khoản Google thuần (passwordHash=null) không NPE và trả 401")
    void login_GoogleOnlyUserWithoutPassword_ThrowsUnauthorizedWithoutNpe() {
        sampleUser.setPasswordHash(null);
        LoginRequest request = LoginRequest.builder()
                .email("john@example.com")
                .password("Password1")
                .build();

        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.matches(eq("Password1"), anyString())).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.login(request, "127.0.0.1"));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.getCode());
        verify(loginAttemptLimiter).recordFailure("john@example.com", "127.0.0.1");
        verify(refreshTokenService, never()).issueNewFamily(any());
    }

    @Test
    void loginWithGoogle_NewUser_CreatesUnverifiedPasswordlessUserLinksOAuthAndSendsOtp() {
        var verified = new GoogleIdTokenVerifier.VerifiedGoogleUser(
                "google-sub-1", "newgoogle@example.com", true, "Google User", "https://lh3.googleusercontent.com/a.jpg"
        );
        when(googleIdTokenVerifier.verify("valid-id-token")).thenReturn(verified);
        when(userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, "google-sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail("newgoogle@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(55L);
            return u;
        });
        when(otpService.issue(55L, AuthActionTokenType.EMAIL_VERIFY, false))
                .thenReturn(new OtpService.IssuedOtp("654321", 10L));
        when(jwtTokenProvider.issueToken(55L, UserRole.USER, 0))
                .thenReturn(new JwtTokenProvider.IssuedToken("googleJwt", 900L, NOW.plusSeconds(900)));
        when(refreshTokenService.issueNewFamily(55L)).thenReturn("googleRefresh");

        AuthService.AuthSession session = authService.loginWithGoogle(new GoogleLoginRequest("valid-id-token"));

        assertEquals("googleJwt", session.response().accessToken());
        assertEquals("googleRefresh", session.rawRefreshToken());
        assertFalse(session.response().user().emailVerified());
        assertFalse(session.response().user().hasPassword());

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertNull(userCaptor.getValue().getPasswordHash());
        assertNull(userCaptor.getValue().getPhoneNumber());
        assertNull(userCaptor.getValue().getEmailVerifiedAt());
        verify(userOAuthAccountRepository).saveAndFlush(any(UserOAuthAccount.class));

        ArgumentCaptor<OtpEmailEvent> eventCaptor = ArgumentCaptor.forClass(OtpEmailEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertEquals("newgoogle@example.com", eventCaptor.getValue().toEmail());
        assertEquals(AuthActionTokenType.EMAIL_VERIFY, eventCaptor.getValue().tokenType());
        assertEquals("654321", eventCaptor.getValue().code());
    }

    @Test
    void loginWithGoogle_ExistingLinkedUnverifiedUser_LogsInWithoutIssuingExtraOtp() {
        sampleUser.setPasswordHash(null);
        sampleUser.setEmailVerifiedAt(null);
        var verified = new GoogleIdTokenVerifier.VerifiedGoogleUser(
                "google-sub-1", "john@example.com", true, "John Doe", null
        );
        UserOAuthAccount link = UserOAuthAccount.builder()
                .id(10L).userId(1L).provider(OAuthProvider.GOOGLE).providerUserId("google-sub-1").email("john@example.com").build();
        when(googleIdTokenVerifier.verify("id-token")).thenReturn(verified);
        when(userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, "google-sub-1"))
                .thenReturn(Optional.of(link));
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));
        when(jwtTokenProvider.issueToken(1L, UserRole.USER, 0))
                .thenReturn(new JwtTokenProvider.IssuedToken("jwt", 900L, NOW.plusSeconds(900)));
        when(refreshTokenService.issueNewFamily(1L)).thenReturn("rt");

        AuthService.AuthSession session = authService.loginWithGoogle(new GoogleLoginRequest("id-token"));

        assertEquals("jwt", session.response().accessToken());
        assertFalse(session.response().user().emailVerified());
        assertFalse(session.response().user().hasPassword());
        verify(otpService, never()).issue(any(), any(), anyBoolean());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void loginWithGoogle_ExistingLinkedVerifiedUser_LogsInDirectlyWithEmailVerifiedTrue() {
        var verified = new GoogleIdTokenVerifier.VerifiedGoogleUser(
                "google-sub-1", "john@example.com", true, "John Doe", null
        );
        UserOAuthAccount link = UserOAuthAccount.builder()
                .id(10L).userId(1L).provider(OAuthProvider.GOOGLE).providerUserId("google-sub-1").email("john@example.com").build();
        when(googleIdTokenVerifier.verify("id-token")).thenReturn(verified);
        when(userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, "google-sub-1"))
                .thenReturn(Optional.of(link));
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));
        when(jwtTokenProvider.issueToken(1L, UserRole.USER, 0))
                .thenReturn(new JwtTokenProvider.IssuedToken("jwt", 900L, NOW.plusSeconds(900)));
        when(refreshTokenService.issueNewFamily(1L)).thenReturn("rt");

        AuthService.AuthSession session = authService.loginWithGoogle(new GoogleLoginRequest("id-token"));

        assertEquals("jwt", session.response().accessToken());
        assertTrue(session.response().user().emailVerified());
        verify(userRepository, never()).save(any());
        verify(userOAuthAccountRepository, never()).saveAndFlush(any());
        verify(otpService, never()).issue(any(), any(), anyBoolean());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void loginWithGoogle_ExistingVerifiedEmailUser_AutoLinksGoogleAccount() {
        var verified = new GoogleIdTokenVerifier.VerifiedGoogleUser(
                "google-sub-2", "john@example.com", true, "John Doe", null
        );
        when(googleIdTokenVerifier.verify("id-token")).thenReturn(verified);
        when(userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, "google-sub-2"))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        when(jwtTokenProvider.issueToken(1L, UserRole.USER, 0))
                .thenReturn(new JwtTokenProvider.IssuedToken("jwt", 900L, NOW.plusSeconds(900)));
        when(refreshTokenService.issueNewFamily(1L)).thenReturn("rt");

        AuthService.AuthSession session = authService.loginWithGoogle(new GoogleLoginRequest("id-token"));

        assertEquals(1L, session.response().user().id());
        verify(userOAuthAccountRepository).saveAndFlush(any(UserOAuthAccount.class));
    }

    @Test
    void loginWithGoogle_ExistingUnverifiedEmailUser_Throws409ConflictWithoutLinking() {
        sampleUser.setEmailVerifiedAt(null);
        var verified = new GoogleIdTokenVerifier.VerifiedGoogleUser(
                "google-sub-3", "john@example.com", true, "John Doe", null
        );
        when(googleIdTokenVerifier.verify("id-token")).thenReturn(verified);
        when(userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, "google-sub-3"))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequest("id-token")));

        assertEquals(ErrorCode.OAUTH_EMAIL_CONFLICT_UNVERIFIED, ex.getCode());
        verify(userOAuthAccountRepository, never()).saveAndFlush(any());
        verify(refreshTokenService, never()).issueNewFamily(any());
    }

    @Test
    void loginWithGoogle_BannedLinkedUser_Throws403AccountBanned() {
        sampleUser.setStatus(UserStatus.BANNED);
        var verified = new GoogleIdTokenVerifier.VerifiedGoogleUser(
                "google-sub-1", "john@example.com", true, "John Doe", null
        );
        UserOAuthAccount link = UserOAuthAccount.builder()
                .id(10L).userId(1L).provider(OAuthProvider.GOOGLE).providerUserId("google-sub-1").email("john@example.com").build();
        when(googleIdTokenVerifier.verify("id-token")).thenReturn(verified);
        when(userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, "google-sub-1"))
                .thenReturn(Optional.of(link));
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequest("id-token")));

        assertEquals(ErrorCode.ACCOUNT_BANNED, ex.getCode());
        verify(refreshTokenService, never()).issueNewFamily(any());
    }

    @Test
    void verifyEmail_ValidOtp_MarksVerifiedAndReturnsProfile() {
        sampleUser.setEmailVerifiedAt(null);
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));

        UserProfileResponse res = authService.verifyEmail(1L, new VerifyEmailRequest("654321"));

        verify(otpService).verifyAndConsume(1L, AuthActionTokenType.EMAIL_VERIFY, "654321");
        verify(userRepository).markEmailVerifiedIfNull(1L, NOW);
        assertTrue(res.emailVerified());
    }

    @Test
    void resendVerificationEmail_AlreadyVerified_IsIdempotentNoOp() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));

        boolean sent = authService.resendVerificationEmail(1L);

        assertFalse(sent);
        verify(otpService, never()).issue(any(), any(), anyBoolean());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void forgotPassword_UnknownEmailOrCooldown_SuppressesErrorForAntiEnumeration() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        assertDoesNotThrow(() -> authService.forgotPassword(new ForgotPasswordRequest("missing@example.com"), "127.0.0.1"));

        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        when(otpService.issue(1L, AuthActionTokenType.PASSWORD_RESET, true))
                .thenThrow(new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "cooldown"));
        assertDoesNotThrow(() -> authService.forgotPassword(new ForgotPasswordRequest("john@example.com"), "127.0.0.1"));

        verify(forgotPasswordIpLimiter, times(2)).checkAndRecord("127.0.0.1");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void resetPassword_ValidOtp_UpdatesPasswordMarksVerifiedIncrementsVersionAndRevokesAll() {
        sampleUser.setEmailVerifiedAt(null);
        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.encode("NewStrong1")).thenReturn("encodedNew");

        authService.resetPassword(new ResetPasswordRequest("john@example.com", "112233", "NewStrong1"));

        verify(otpService).verifyAndConsume(1L, AuthActionTokenType.PASSWORD_RESET, "112233");
        verify(userRepository).resetPasswordVerifyEmailAndIncrementTokenVersion(1L, "encodedNew", NOW);
        verify(refreshTokenService).revokeAllForUser(1L);
    }

    @Test
    void resetPassword_UnknownOrBannedUser_ThrowsGenericInvalidOrExpiredOtp() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        BusinessException ex1 = assertThrows(BusinessException.class,
                () -> authService.resetPassword(new ResetPasswordRequest("missing@example.com", "112233", "NewStrong1")));
        assertEquals(ErrorCode.INVALID_OR_EXPIRED_OTP, ex1.getCode());

        sampleUser.setStatus(UserStatus.BANNED);
        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        BusinessException ex2 = assertThrows(BusinessException.class,
                () -> authService.resetPassword(new ResetPasswordRequest("john@example.com", "112233", "NewStrong1")));
        assertEquals(ErrorCode.INVALID_OR_EXPIRED_OTP, ex2.getCode());
    }

    @Test
    void refresh_ValidToken_RotatesAndIssuesNewAccessToken() {
        Instant expiresAt = Instant.parse("2026-11-22T02:30:00Z");
        when(refreshTokenService.rotate("oldRawToken"))
                .thenReturn(new RefreshTokenService.RotationResult(sampleUser, "newRawToken"));
        when(jwtTokenProvider.issueToken(1L, UserRole.USER, 0))
                .thenReturn(new JwtTokenProvider.IssuedToken("newAccessToken", 900L, expiresAt));

        AuthService.AuthSession session = authService.refresh("oldRawToken");

        assertEquals("newAccessToken", session.response().accessToken());
        assertEquals("newRawToken", session.rawRefreshToken());
        verify(refreshTokenService).rotate("oldRawToken");
    }

    @Test
    void login_WrongPassword_RecordsFailureAndThrowsUnauthorized() {
        LoginRequest request = LoginRequest.builder()
                .email("john@example.com")
                .password("wrongPassword")
                .build();

        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.matches("wrongPassword", "encodedPassword")).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.login(request, "127.0.0.1"));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.getCode());
        verify(loginAttemptLimiter).recordFailure("john@example.com", "127.0.0.1");
        verify(refreshTokenService, never()).issueNewFamily(any());
    }

    @Test
    void login_NonExistentEmail_StillRunsPasswordMatchesAndThrowsUnauthorized() {
        LoginRequest request = LoginRequest.builder()
                .email("unknown@example.com")
                .password("SomePass123")
                .build();

        when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.matches(eq("SomePass123"), anyString())).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.login(request, "127.0.0.1"));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.getCode());
        verify(passwordEncoder).matches(eq("SomePass123"), anyString());
        verify(loginAttemptLimiter).recordFailure("unknown@example.com", "127.0.0.1");
    }

    @Test
    void login_BannedUser_ThrowsAccountBanned() {
        sampleUser.setStatus(UserStatus.BANNED);

        LoginRequest request = LoginRequest.builder()
                .email("john@example.com")
                .password("Password1")
                .build();

        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.matches("Password1", "encodedPassword")).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.login(request, "127.0.0.1"));
        assertEquals(ErrorCode.ACCOUNT_BANNED, ex.getCode());
        verify(loginAttemptLimiter, never()).recordFailure(any(), any());
    }

    @Test
    void logout_RevokesCurrentDeviceFamilyWithoutTouchingTokenVersion() {
        authService.logout("raw-device-a-token");

        verify(refreshTokenService).revokeByRawTokenIfPresent("raw-device-a-token");
        verify(userRepository, never()).incrementTokenVersion(any());
        verify(refreshTokenService, never()).revokeAllForUser(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void logoutAll_IncreasesTokenVersionAndRevokesAllRefreshTokens() {
        when(userRepository.incrementTokenVersion(1L)).thenReturn(1);

        authService.logoutAll(1L);

        verify(userRepository).incrementTokenVersion(1L);
        verify(refreshTokenService).revokeAllForUser(1L);
        verify(userRepository, never()).save(any());
    }

    @Test
    void logoutAll_UserNotFound_ThrowsNotFound() {
        when(userRepository.incrementTokenVersion(999L)).thenReturn(0);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.logoutAll(999L));
        assertEquals(ErrorCode.NOT_FOUND, ex.getCode());
        verify(refreshTokenService, never()).revokeAllForUser(any());
    }
}
