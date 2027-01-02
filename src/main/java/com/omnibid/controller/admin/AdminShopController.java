package com.omnibid.controller.admin;

import com.omnibid.common.ApiResponse;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminDeactivateShopRequest;
import com.omnibid.dto.admin.AdminReactivateShopRequest;
import com.omnibid.dto.admin.AdminShopDetailResponse;
import com.omnibid.dto.admin.AdminShopItemResponse;
import com.omnibid.enums.SellerTier;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.admin.AdminShopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin - Shops", description = "Quản trị: giám sát và vô hiệu hóa/kích hoạt lại gian hàng")
@RestController
@RequestMapping("/api/v1/admin/shops")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminShopController {

    private final AdminShopService adminShopService;

    @GetMapping
    @Operation(summary = "Danh sách gian hàng cho quản trị viên (gồm cả gian hàng bị tắt và chủ bị khóa)")
    public ApiResponse<PageResponse<AdminShopItemResponse>> getShops(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean isActive,
            @RequestParam(required = false) SellerTier tier,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(adminShopService.getShops(CurrentUser.of(userDetails), keyword, isActive, tier, pageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Chi tiết gian hàng cho quản trị viên")
    public ApiResponse<AdminShopDetailResponse> getShopById(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id
    ) {
        return ApiResponse.ok(adminShopService.getShopById(CurrentUser.of(userDetails), id));
    }

    @PostMapping("/{id}/deactivate")
    @Operation(summary = "Vô hiệu hóa gian hàng (không hủy các phiên đang diễn ra)")
    public ApiResponse<AdminShopDetailResponse> deactivateShop(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody AdminDeactivateShopRequest request
    ) {
        return ApiResponse.ok(adminShopService.deactivateShop(CurrentUser.of(userDetails), id, request.reason()));
    }

    @PostMapping("/{id}/reactivate")
    @Operation(summary = "Kích hoạt lại gian hàng đã bị vô hiệu hóa")
    public ApiResponse<AdminShopDetailResponse> reactivateShop(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) AdminReactivateShopRequest request
    ) {
        String note = request != null ? request.note() : null;
        return ApiResponse.ok(adminShopService.reactivateShop(CurrentUser.of(userDetails), id, note));
    }
}
