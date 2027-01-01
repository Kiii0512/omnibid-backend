package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.user.EmailPreferencesResponse;
import com.omnibid.dto.user.UpdateEmailPreferencesRequest;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.EmailPreferenceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Email Preferences", description = "Tùy chọn nhận email thông báo tùy chọn của người dùng")
@RestController
@RequestMapping("/api/v1/me/email-preferences")
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER')")
public class EmailPreferenceController {

    private final EmailPreferenceService emailPreferenceService;

    @GetMapping
    @Operation(summary = "Lấy cài đặt nhận email thông báo tùy chọn của tôi")
    public ApiResponse<EmailPreferencesResponse> getMyEmailPreferences(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(emailPreferenceService.getMyPreferences(CurrentUser.of(userDetails).id()));
    }

    @PutMapping
    @Operation(summary = "Cập nhật cài đặt nhận email thông báo tùy chọn của tôi")
    public ApiResponse<EmailPreferencesResponse> updateMyEmailPreferences(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody UpdateEmailPreferencesRequest request
    ) {
        return ApiResponse.ok(emailPreferenceService.updateMyPreferences(CurrentUser.of(userDetails).id(), request));
    }
}
