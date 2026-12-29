package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auth.ForgotPasswordRequest;
import com.omnibid.dto.auth.GoogleLoginRequest;
import com.omnibid.dto.auth.LoginRequest;
import com.omnibid.dto.auth.LoginResponse;
import com.omnibid.dto.auth.RegisterRequest;
import com.omnibid.dto.auth.ResetPasswordRequest;
import com.omnibid.dto.auth.VerifyEmailRequest;
import com.omnibid.dto.user.UserProfileResponse;
import com.omnibid.dto.user.UserSummary;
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
import com.omnibid.service.AuthService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
public class AuthServiceImpl implements AuthService {

    private static final String INVALID_CREDENTIALS_MESSAGE = "Email hoặc mật khẩu không đúng";
    private static final String GOOGLE_ONLY_LOGIN_MESSAGE =
            "Tài khoản này được tạo bằng Google. Vui lòng đăng nhập bằng Google hoặc đặt mật khẩu.";
    private static final String DUMMY_PASSWORD_HASH = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final UserRepository userRepository;
    private final UserOAuthAccountRepository userOAuthAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final ForgotPasswordIpLimiter forgotPasswordIpLimiter;
    private final RefreshTokenService refreshTokenService;
    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final OtpService otpService;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public AuthServiceImpl(
            UserRepository userRepository,
            UserOAuthAccountRepository userOAuthAccountRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            LoginAttemptLimiter loginAttemptLimiter,
            ForgotPasswordIpLimiter forgotPasswordIpLimiter,
            RefreshTokenService refreshTokenService,
            GoogleIdTokenVerifier googleIdTokenVerifier,
            OtpService otpService,
            ApplicationEventPublisher eventPublisher,
            AppProperties appProperties,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.userOAuthAccountRepository = userOAuthAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.loginAttemptLimiter = loginAttemptLimiter;
        this.forgotPasswordIpLimiter = forgotPasswordIpLimiter;
        this.refreshTokenService = refreshTokenService;
        this.googleIdTokenVerifier = googleIdTokenVerifier;
        this.otpService = otpService;
        this.eventPublisher = eventPublisher;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public AuthServiceImpl(
            UserRepository userRepository,
            UserOAuthAccountRepository userOAuthAccountRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            LoginAttemptLimiter loginAttemptLimiter,
            ForgotPasswordIpLimiter forgotPasswordIpLimiter,
            RefreshTokenService refreshTokenService,
            GoogleIdTokenVerifier googleIdTokenVerifier,
            OtpService otpService,
            ApplicationEventPublisher eventPublisher,
            Clock clock
    ) {
        this(userRepository, userOAuthAccountRepository, passwordEncoder, jwtTokenProvider, loginAttemptLimiter,
                forgotPasswordIpLimiter, refreshTokenService, googleIdTokenVerifier, otpService, eventPublisher,
                new AppProperties(), clock);
    }

    @Override
    @Transactional
    public UserProfileResponse register(RegisterRequest request) {
        String normalizedEmail = normalizeEmail(request.getEmail());
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Email đã được đăng ký",
                    Map.of("fields", Map.of("email", "Email đã được đăng ký"))
            );
        }

        String phoneNumber = request.getPhoneNumber();
        if (phoneNumber != null) {
            phoneNumber = phoneNumber.isBlank() ? null : phoneNumber.trim();
        }

        User user = User.builder()
                .fullName(request.getFullName().trim())
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .phoneNumber(phoneNumber)
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .tokenVersion(0)
                .emailVerifiedAt(null)
                .build();

        User savedUser = userRepository.save(user);
        enqueueInitialVerificationOtp(savedUser);

        return mapToProfile(savedUser);
    }

    @Override
    @Transactional
    public AuthSession login(LoginRequest request, String clientIp) {
        String normalizedEmail = normalizeEmail(request.getEmail());

        loginAttemptLimiter.checkAllowed(normalizedEmail, clientIp);

        User user = userRepository.findByEmail(normalizedEmail).orElse(null);
        if (user != null && !user.hasPassword()) {
            passwordEncoder.matches(request.getPassword(), DUMMY_PASSWORD_HASH);
            loginAttemptLimiter.recordFailure(normalizedEmail, clientIp);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, GOOGLE_ONLY_LOGIN_MESSAGE);
        }

        String candidateHash = user != null ? user.getPasswordHash() : DUMMY_PASSWORD_HASH;
        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), candidateHash);
        if (user == null || !passwordMatches) {
            loginAttemptLimiter.recordFailure(normalizedEmail, clientIp);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS_MESSAGE);
        }

        if (user.isBanned()) {
            throw new BusinessException(ErrorCode.ACCOUNT_BANNED, user.bannedMessage());
        }

        loginAttemptLimiter.recordSuccess(normalizedEmail, clientIp);

        LoginResponse response = buildLoginResponse(user);
        String rawRefreshToken = refreshTokenService.issueNewFamily(user.getId());
        return new AuthSession(response, rawRefreshToken);
    }

    @Override
    @Transactional
    public AuthSession loginWithGoogle(GoogleLoginRequest request) {
        GoogleIdTokenVerifier.VerifiedGoogleUser googleUser = googleIdTokenVerifier.verify(request.idToken());
        String normalizedEmail = normalizeEmail(googleUser.email());

        User user = resolveOrCreateGoogleUser(googleUser, normalizedEmail);
        if (user.isBanned()) {
            throw new BusinessException(ErrorCode.ACCOUNT_BANNED, user.bannedMessage());
        }

        LoginResponse response = buildLoginResponse(user);
        String rawRefreshToken = refreshTokenService.issueNewFamily(user.getId());
        return new AuthSession(response, rawRefreshToken);
    }

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthSession refresh(String rawRefreshToken) {
        RefreshTokenService.RotationResult rotated = refreshTokenService.rotate(rawRefreshToken);
        LoginResponse response = buildLoginResponse(rotated.user());
        return new AuthSession(response, rotated.newRawRefreshToken());
    }

    @Override
    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeByRawTokenIfPresent(rawRefreshToken);
    }

    @Override
    @Transactional
    public void logoutAll(Long userId) {
        int updated = userRepository.incrementTokenVersion(userId);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng");
        }
        refreshTokenService.revokeAllForUser(userId);
    }

    @Override
    @Transactional
    public UserProfileResponse verifyEmail(Long userId, VerifyEmailRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        if (user.isEmailVerified()) {
            return mapToProfile(user);
        }

        otpService.verifyAndConsume(userId, AuthActionTokenType.EMAIL_VERIFY, request.code());

        Instant now = clock.instant();
        userRepository.markEmailVerifiedIfNull(userId, now);
        user.setEmailVerifiedAt(now);
        return mapToProfile(user);
    }

    @Override
    @Transactional
    public boolean resendVerificationEmail(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        if (user.isEmailVerified()) {
            return false;
        }

        OtpService.IssuedOtp otp = otpService.issue(userId, AuthActionTokenType.EMAIL_VERIFY, true);
        eventPublisher.publishEvent(new OtpEmailEvent(
                user.getEmail(),
                user.getFullName(),
                AuthActionTokenType.EMAIL_VERIFY,
                otp.code(),
                otp.ttlMinutes()
        ));
        return true;
    }

    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordRequest request, String clientIp) {
        forgotPasswordIpLimiter.checkAndRecord(clientIp);
        String normalizedEmail = normalizeEmail(request.email());

        Optional<User> userOpt = userRepository.findByEmail(normalizedEmail);
        if (userOpt.isEmpty() || userOpt.get().isBanned()) {
            return;
        }

        User user = userOpt.get();
        try {
            OtpService.IssuedOtp otp = otpService.issue(user.getId(), AuthActionTokenType.PASSWORD_RESET, true);
            eventPublisher.publishEvent(new OtpEmailEvent(
                    user.getEmail(),
                    user.getFullName(),
                    AuthActionTokenType.PASSWORD_RESET,
                    otp.code(),
                    otp.ttlMinutes()
            ));
        } catch (BusinessException ex) {
            if (ex.getCode() == ErrorCode.TOO_MANY_REQUESTS) {
                log.debug("Suppressed password-reset OTP rate limit for anti-enumeration: userId={}", user.getId());
                return;
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        User user = userRepository.findByEmail(normalizedEmail).orElse(null);
        if (user == null || user.isBanned()) {
            throw new BusinessException(ErrorCode.INVALID_OR_EXPIRED_OTP);
        }

        otpService.verifyAndConsume(user.getId(), AuthActionTokenType.PASSWORD_RESET, request.code());

        userRepository.resetPasswordVerifyEmailAndIncrementTokenVersion(
                user.getId(),
                passwordEncoder.encode(request.newPassword()),
                clock.instant()
        );
        refreshTokenService.revokeAllForUser(user.getId());
    }

    private User resolveOrCreateGoogleUser(GoogleIdTokenVerifier.VerifiedGoogleUser googleUser, String normalizedEmail) {
        Optional<UserOAuthAccount> existingLink =
                userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, googleUser.sub());
        if (existingLink.isPresent()) {
            return userRepository.findById(existingLink.get().getUserId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "Tài khoản liên kết không tồn tại"));
        }

        Optional<User> existingByEmail = userRepository.findByEmail(normalizedEmail);
        if (existingByEmail.isPresent()) {
            User existingUser = existingByEmail.get();
            if (!existingUser.isEmailVerified()) {
                throw new BusinessException(ErrorCode.OAUTH_EMAIL_CONFLICT_UNVERIFIED);
            }
            if (existingUser.isBanned()) {
                throw new BusinessException(ErrorCode.ACCOUNT_BANNED, existingUser.bannedMessage());
            }
            linkGoogleAccountSafely(existingUser.getId(), googleUser.sub(), normalizedEmail);
            return existingUser;
        }

        User newUser = User.builder()
                .fullName(googleUser.fullName())
                .email(normalizedEmail)
                .passwordHash(null)
                .phoneNumber(null)
                .avatarUrl(googleUser.pictureUrl())
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .tokenVersion(0)
                .emailVerifiedAt(null)
                .build();

        User savedUser = userRepository.save(newUser);
        linkGoogleAccountSafely(savedUser.getId(), googleUser.sub(), normalizedEmail);
        enqueueInitialVerificationOtp(savedUser);
        return savedUser;
    }

    private void enqueueInitialVerificationOtp(User user) {
        try {
            OtpService.IssuedOtp otp = otpService.issue(user.getId(), AuthActionTokenType.EMAIL_VERIFY, false);
            eventPublisher.publishEvent(new OtpEmailEvent(
                    user.getEmail(),
                    user.getFullName(),
                    AuthActionTokenType.EMAIL_VERIFY,
                    otp.code(),
                    otp.ttlMinutes()
            ));
        } catch (RuntimeException ex) {
            log.warn("Failed to enqueue verification OTP for newly created userId={}: {}",
                    user.getId(), ex.getMessage());
        }
    }

    private void linkGoogleAccountSafely(Long userId, String providerUserId, String email) {
        UserOAuthAccount link = UserOAuthAccount.builder()
                .userId(userId)
                .provider(OAuthProvider.GOOGLE)
                .providerUserId(providerUserId)
                .email(email)
                .build();
        try {
            userOAuthAccountRepository.saveAndFlush(link);
        } catch (DataIntegrityViolationException ex) {
            Optional<UserOAuthAccount> concurrent =
                    userOAuthAccountRepository.findByProviderAndProviderUserId(OAuthProvider.GOOGLE, providerUserId);
            if (concurrent.isPresent() && concurrent.get().getUserId().equals(userId)) {
                return;
            }
            throw new BusinessException(ErrorCode.CONFLICT, "Tài khoản Google đã được liên kết với tài khoản khác");
        }
    }

    private LoginResponse buildLoginResponse(User user) {
        JwtTokenProvider.IssuedToken issuedToken = jwtTokenProvider.issueToken(
                user.getId(),
                user.getRole(),
                user.getTokenVersion()
        );

        UserSummary summary = new UserSummary(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                user.getStatus(),
                user.getAvatarUrl(),
                user.isEmailVerified(),
                user.hasPassword()
        );

        return new LoginResponse(
                issuedToken.accessToken(),
                "Bearer",
                issuedToken.expiresInSeconds(),
                issuedToken.expiresAt(),
                user.getRole(),
                summary
        );
    }

    private UserProfileResponse mapToProfile(User user) {
        int maxWarnings = appProperties != null ? Math.max(1, appProperties.getModeration().getMaxWarningsBeforeBan()) : 3;
        return new UserProfileResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getAvatarUrl(),
                user.getAddress(),
                user.getRole(),
                user.getStatus(),
                user.getCreatedAt(),
                user.isEmailVerified(),
                user.hasPassword(),
                user.getWarningCount(),
                maxWarnings,
                user.getBannedAt(),
                user.getBanReason()
        );
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
