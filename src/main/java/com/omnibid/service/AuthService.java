package com.omnibid.service;

import com.omnibid.dto.auth.ForgotPasswordRequest;
import com.omnibid.dto.auth.GoogleLoginRequest;
import com.omnibid.dto.auth.LoginRequest;
import com.omnibid.dto.auth.LoginResponse;
import com.omnibid.dto.auth.RegisterRequest;
import com.omnibid.dto.auth.ResetPasswordRequest;
import com.omnibid.dto.auth.VerifyEmailRequest;
import com.omnibid.dto.user.UserProfileResponse;

public interface AuthService {

    record AuthSession(LoginResponse response, String rawRefreshToken) {}

    UserProfileResponse register(RegisterRequest request);

    AuthSession login(LoginRequest request, String clientIp);

    AuthSession loginWithGoogle(GoogleLoginRequest request);

    AuthSession refresh(String rawRefreshToken);

    void logout(String rawRefreshToken);

    void logoutAll(Long userId);

    UserProfileResponse verifyEmail(Long userId, VerifyEmailRequest request);

    boolean resendVerificationEmail(Long userId);

    void forgotPassword(ForgotPasswordRequest request, String clientIp);

    void resetPassword(ResetPasswordRequest request);
}
