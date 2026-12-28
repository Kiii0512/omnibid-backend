package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.common.BusinessException;
import com.omnibid.common.MessageResponse;
import com.omnibid.dto.auth.ForgotPasswordRequest;
import com.omnibid.dto.auth.GoogleLoginRequest;
import com.omnibid.dto.auth.LoginRequest;
import com.omnibid.dto.auth.LoginResponse;
import com.omnibid.dto.auth.RegisterRequest;
import com.omnibid.dto.auth.ResetPasswordRequest;
import com.omnibid.dto.auth.VerifyEmailRequest;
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

@Tag(name = "Auth", description = "Đăng ký, đăng nhập (email/Google), xác minh email OTP, quên mật khẩu OTP, làm mới token, đăng xuất")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final String LOGOUT_CURRENT_DEVICE_MESSAGE =
            "Đăng xuất thành công khỏi thiết bị hiện tại";
    private static final String LOGOUT_ALL_SUCCESS_MESSAGE =
            "Đăng xuất thành công, mọi phiên đăng nhập của tài khoản đã kết thúc";
    private static final String FORGOT_PASSWORD_MESSAGE =
            "Nếu email tồn tại trong hệ thống, mã xác nhận 6 chữ số đã được gửi.";
    private static final String RESET_PASSWORD_SUCCESS_MESSAGE =
            "Đặt lại mật khẩu thành công, vui lòng đăng nhập lại";
    private static final String RESEND_VERIFY_SENT_MESSAGE =
            "Mã xác minh 6 chữ số mới đã được gửi tới email của bạn";
    private static final String RESEND_VERIFY_ALREADY_VERIFIED_MESSAGE =
            "Email của bạn đã được xác minh trước đó";

    private final AuthService authService;
    private final ClientIpResolver clientIpResolver;
    private final RefreshTokenCookieHelper refreshTokenCookieHelper;

    @Operation(
            summary = "Đăng ký tài khoản mới",
            description = "Tạo tài khoản USER mới (chưa xác minh email), trả về hồ sơ (không tự cấp token) và gửi mã OTP xác minh 6 chữ số sau COMMIT."
    )
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UserProfileResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request));
    }

    @Operation(
            summary = "Đăng nhập bằng email và mật khẩu",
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
            summary = "Đăng nhập bằng Google ID token",
            description = "Xác thực Google id_token qua Google JWKS (iss, aud, exp, email_verified). Tài khoản tạo mới từ Google bắt đầu với emailVerified=false và nhận mã OTP 6 chữ số EMAIL_VERIFY sau COMMIT; tài khoản email cũ đã xác minh sẽ tự liên kết; trả 409 nếu email đã tồn tại nhưng chưa xác minh."
    )
    @PostMapping("/google")
    public ApiResponse<LoginResponse> loginWithGoogle(
            @Valid @RequestBody GoogleLoginRequest request,
            HttpServletResponse httpResponse
    ) {
        AuthService.AuthSession session = authService.loginWithGoogle(request);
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
            summary = "Đăng xuất thiết bị hiện tại",
            description = "Thu hồi chuỗi refresh token (family_id) của thiết bị hiện tại từ HttpOnly cookie và xóa cookie. Không làm tăng token_version và không ảnh hưởng các thiết bị khác; idempotent khi thiếu hoặc token đã thu hồi."
    )
    @PostMapping("/logout")
    public ApiResponse<MessageResponse> logout(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        refreshTokenCookieHelper.validateOrigin(httpRequest);
        String rawRefreshToken = refreshTokenCookieHelper.extractRefreshToken(httpRequest).orElse(null);
        authService.logout(rawRefreshToken);
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                refreshTokenCookieHelper.buildClearCookie().toString()
        );
        return ApiResponse.ok(new MessageResponse(LOGOUT_CURRENT_DEVICE_MESSAGE));
    }

    @Operation(
            summary = "Đăng xuất khỏi mọi thiết bị",
            description = "Tăng token_version để vô hiệu hóa mọi access token cũ, thu hồi toàn bộ refresh token của tài khoản trên tất cả thiết bị và xóa HttpOnly cookie."
    )
    @PostMapping("/logout-all")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    public ApiResponse<MessageResponse> logoutAll(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            HttpServletResponse httpResponse
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        authService.logoutAll(currentUser.id());
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                refreshTokenCookieHelper.buildClearCookie().toString()
        );
        return ApiResponse.ok(new MessageResponse(LOGOUT_ALL_SUCCESS_MESSAGE));
    }

    @Operation(
            summary = "Xác minh địa chỉ email bằng mã OTP 6 chữ số",
            description = "Xác thực mã OTP EMAIL_VERIFY của người dùng hiện tại, cập nhật email_verified_at và trả về hồ sơ đã cập nhật (emailVerified = true)."
    )
    @PostMapping("/verify-email")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    public ApiResponse<UserProfileResponse> verifyEmail(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody VerifyEmailRequest request
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        return ApiResponse.ok(authService.verifyEmail(currentUser.id(), request));
    }

    @Operation(
            summary = "Gửi lại mã OTP xác minh email",
            description = "Kiểm tra cooldown 60 giây và giới hạn 5 mã/giờ, sinh mã OTP 6 chữ số mới (vô hiệu mã cũ) và gửi email sau COMMIT. Idempotent nếu email đã xác minh."
    )
    @PostMapping("/verify-email/resend")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    public ApiResponse<MessageResponse> resendVerificationEmail(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        boolean sent = authService.resendVerificationEmail(currentUser.id());
        return ApiResponse.ok(new MessageResponse(
                sent ? RESEND_VERIFY_SENT_MESSAGE : RESEND_VERIFY_ALREADY_VERIFIED_MESSAGE
        ));
    }

    @Operation(
            summary = "Yêu cầu mã OTP đặt lại mật khẩu",
            description = "Luôn trả 200 OK cùng thông điệp chung để chống dò email tồn tại. Gửi mã OTP 6 chữ số sau COMMIT nếu tài khoản tồn tại, đang ACTIVE và không vi phạm giới hạn gửi."
    )
    @PostMapping("/forgot-password")
    public ApiResponse<MessageResponse> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        authService.forgotPassword(request, clientIpResolver.resolve(httpRequest));
        return ApiResponse.ok(new MessageResponse(FORGOT_PASSWORD_MESSAGE));
    }

    @Operation(
            summary = "Đặt lại mật khẩu bằng mã OTP 6 chữ số",
            description = "Xác thực OTP PASSWORD_RESET, cập nhật mật khẩu BCrypt, đánh dấu email đã xác minh nếu chưa, tăng token_version và thu hồi toàn bộ refresh token trên mọi thiết bị."
    )
    @PostMapping("/reset-password")
    public ApiResponse<MessageResponse> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletResponse httpResponse
    ) {
        authService.resetPassword(request);
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                refreshTokenCookieHelper.buildClearCookie().toString()
        );
        return ApiResponse.ok(new MessageResponse(RESET_PASSWORD_SUCCESS_MESSAGE));
    }
}
