package com.omnibid.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.omnibid.common.ApiResponse;
import com.omnibid.common.MessageResponse;
import com.omnibid.dto.user.AvatarResponse;
import com.omnibid.dto.user.ChangePasswordRequest;
import com.omnibid.dto.user.SetPasswordRequest;
import com.omnibid.dto.user.UpdateProfileRequest;
import com.omnibid.dto.user.UserProfileResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.security.RefreshTokenCookieHelper;
import com.omnibid.service.UserService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Users", description = "Hồ sơ người dùng hiện tại, đổi mật khẩu, ảnh đại diện")
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class UserController {

    private final UserService userService;
    private final RefreshTokenCookieHelper refreshTokenCookieHelper;

    @GetMapping("/me")
    public ApiResponse<UserProfileResponse> getMyProfile(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        return ApiResponse.ok(userService.getProfile(currentUser.id()));
    }

    @PatchMapping("/me")
    public ApiResponse<UserProfileResponse> updateMyProfile(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody UpdateProfileRequest request
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        return ApiResponse.ok(userService.updateProfile(currentUser.id(), request));
    }

    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<AvatarResponse> uploadAvatar(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestPart(value = "file", required = false) MultipartFile file
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        return ApiResponse.ok(userService.updateAvatar(currentUser.id(), file));
    }

    @PatchMapping("/me/password")
    public ApiResponse<MessageResponse> changePassword(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        userService.changePassword(currentUser.id(), request);
        return ApiResponse.ok(new MessageResponse("Đổi mật khẩu thành công, vui lòng đăng nhập lại"));
    }

    @Operation(
            summary = "Đặt mật khẩu lần đầu cho tài khoản đăng nhập bằng Google",
            description = "Chỉ cho phép khi tài khoản chưa có mật khẩu (hasPassword = false). Tăng token_version, thu hồi toàn bộ refresh token và xóa cookie."
    )
    @PostMapping("/me/set-password")
    public ApiResponse<MessageResponse> setPassword(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody SetPasswordRequest request,
            HttpServletResponse httpResponse
    ) {
        CurrentUser currentUser = CurrentUser.of(userDetails);
        userService.setPassword(currentUser.id(), request);
        httpResponse.addHeader(
                HttpHeaders.SET_COOKIE,
                refreshTokenCookieHelper.buildClearCookie().toString()
        );
        return ApiResponse.ok(new MessageResponse("Đặt mật khẩu thành công, vui lòng đăng nhập lại"));
    }
}
