package com.omnibid.controller.admin;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.omnibid.common.ApiResponse;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminBanUserResponse;
import com.omnibid.dto.admin.AdminReasonRequest;
import com.omnibid.dto.admin.AdminUnbanRequest;
import com.omnibid.dto.admin.AdminUnbanUserResponse;
import com.omnibid.dto.admin.AdminUserResponse;
import com.omnibid.dto.strike.AdminCreateStrikeRequest;
import com.omnibid.dto.strike.AdminRevokeStrikeRequest;
import com.omnibid.dto.strike.UserStrikeResponse;
import com.omnibid.dto.strike.UserStrikesOverviewResponse;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.UserStrikeService;
import com.omnibid.service.admin.AdminUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Admin - Users", description = "Quản trị: danh sách, khóa, mở khóa và cảnh báo người dùng")
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final AdminUserService adminUserService;
    private final UserStrikeService userStrikeService;

    @GetMapping
    public ApiResponse<PageResponse<AdminUserResponse>> getUsers(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) UserRole role,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(adminUserService.getUsers(CurrentUser.of(userDetails), keyword, status, role, pageable));
    }

    @PostMapping("/{id}/ban")
    public ApiResponse<AdminBanUserResponse> banUser(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) AdminReasonRequest request
    ) {
        String reason = request != null ? request.reason() : null;
        return ApiResponse.ok(adminUserService.banUser(CurrentUser.of(userDetails), id, reason));
    }

    @PostMapping("/{id}/unban")
    public ApiResponse<AdminUnbanUserResponse> unbanUser(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) AdminUnbanRequest request
    ) {
        String reason = request != null ? request.reason() : null;
        boolean resetWarnings = request != null && Boolean.TRUE.equals(request.resetWarnings());
        return ApiResponse.ok(adminUserService.unbanUser(CurrentUser.of(userDetails), id, reason, resetWarnings));
    }

    @GetMapping("/{id}/strikes")
    @Operation(summary = "Xem lịch sử cảnh báo (strikes) của một người dùng")
    public ApiResponse<UserStrikesOverviewResponse> getUserStrikes(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id
    ) {
        return ApiResponse.ok(userStrikeService.getUserStrikesForAdmin(CurrentUser.of(userDetails), id));
    }

    @PostMapping("/{id}/strikes")
    @Operation(summary = "Ghi nhận cảnh báo thủ công (MANUAL_ADMIN) cho người dùng")
    public ResponseEntity<ApiResponse<UserStrikeResponse>> addManualStrike(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody AdminCreateStrikeRequest request
    ) {
        UserStrikeResponse response = userStrikeService.addManualStrike(
                CurrentUser.of(userDetails), id, request.reasonDetail()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(response));
    }

    @PostMapping("/{id}/strikes/{strikeId}/revoke")
    @Operation(summary = "Thu hồi 1 cảnh báo và tính lại warningCount cho người dùng")
    public ApiResponse<UserStrikeResponse> revokeStrike(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @PathVariable Long strikeId,
            @Valid @RequestBody(required = false) AdminRevokeStrikeRequest request
    ) {
        String revokeReason = request != null ? request.revokeReason() : null;
        return ApiResponse.ok(userStrikeService.revokeStrike(
                CurrentUser.of(userDetails), id, strikeId, revokeReason
        ));
    }
}
