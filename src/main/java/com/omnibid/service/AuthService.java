package com.omnibid.service;

import com.omnibid.dto.auth.LoginRequest;
import com.omnibid.dto.auth.LoginResponse;
import com.omnibid.dto.auth.RegisterRequest;
import com.omnibid.dto.user.UserProfileResponse;

public interface AuthService {

    record AuthSession(LoginResponse response, String rawRefreshToken) {}

    UserProfileResponse register(RegisterRequest request);

    AuthSession login(LoginRequest request, String clientIp);

    AuthSession refresh(String rawRefreshToken);

    void logout(Long userId);
}
