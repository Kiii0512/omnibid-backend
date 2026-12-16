package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.common.BusinessException;
import com.omnibid.common.MessageResponse;
import com.omnibid.dto.auth.LoginRequest;
import com.omnibid.dto.auth.LoginResponse;
import com.omnibid.dto.auth.RegisterRequest;
import com.omnibid.dto.user.UserProfileResponse;
import com.omnibid.security.ClientIpResolver;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.security.RefreshTokenCookieHelper;
import com.omnibid.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Auth", description = "Đăng ký, đăng nhập, làm mới access token (refresh token cookie HttpOnly), đăng xuất")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final String LOGOUT_SUCCESS_MESSAGE =
            "Đăng xuất thành công, mọi phiên đăng nhập của tài khoản đã kết thúc";

    private final AuthService authService;
    private final ClientIpResolver clientIpResolver;
    private final RefreshTokenCookieHelper refreshTokenCookieHelper;

    @Operation(
            summary = "Đăng ký tài khoản mới",
            description = "Tạo tài khoản USER mới và trả về hồ sơ (không tự cấp token)."
    )
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UserProfileResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request));
    }

    @Operation(
            summary = "Đăng nhập",
            description = "Xác thực email/mật khẩu, trả về access token ngắn hạn trong body và đặt refresh token vào HttpOnly cookie."
    )
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        AuthService.AuthSession session = authService.login(request, clientIpResolver.resolve(httpRequest));
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                refreshTokenCookieHelper.buildRefreshCookie(session.rawRefreshToken()).toString()
        );
        return ApiResponse.ok(session.response());
    }

    @Operation(
            summary = "Làm mới access token bằng refresh token cookie",
            description = "Đọc refresh token từ HttpOnly cookie, xoay vòng (rotate) refresh token mới và trả về access token mới. Tự động thu hồi toàn bộ chuỗi token nếu phát hiện tái sử dụng."
    )
    @PostMapping("/refresh")
    public ApiResponse<LoginResponse> refresh(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        refreshTokenCookieHelper.validateOrigin(httpRequest);
        String rawRefreshToken = refreshTokenCookieHelper.extractRefreshToken(httpRequest).orElse(null);
        try {
            AuthService.AuthSession session = authService.refresh(rawRefreshToken);
            httpResponse.addHeader(
                    HttpHeaders.SET_COOKIE,
                    refreshTokenCookieHelper.buildRefreshCookie(session.rawRefreshToken()).toString()
            );
            return ApiResponse.ok(session.response());
        } catch (BusinessException ex) {
            httpResponse.addHeader(
                    HttpHeaders.SET_COOKIE,
                    refreshTokenCookieHelper.buildClearCookie().toString()
            );
            throw ex;
        }
    }

    @Operation(
            summary = "Đăng xuất",
            description = "Tăng token_version để vô hiệu hóa mọi access token cũ, thu hồi toàn bộ refresh token của tài khoản và xóa HttpOnly cookie."
    )
    @PostMapping("/logout")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    public ApiResponse<MessageResponse> logout(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            HttpServletResponse httpResponse
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        authService.logout(currentUser.id());
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                refreshTokenCookieHelper.buildClearCookie().toString()
        );
        return ApiResponse.ok(new MessageResponse(LOGOUT_SUCCESS_MESSAGE));
    }
}
