package com.omnibid.controller.admin;

import io.swagger.v3.oas.annotations.tags.Tag;
import com.omnibid.common.ApiResponse;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminAuctionDetailResponse;
import com.omnibid.dto.admin.AdminAuctionItemResponse;
import com.omnibid.dto.admin.AdminCancelAuctionRequest;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.admin.AdminAuctionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Admin - Auctions", description = "Quản trị: danh sách, chi tiết, hủy phiên")
@RestController
@RequestMapping("/api/v1/admin/auctions")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminAuctionController {

    private final AdminAuctionService adminAuctionService;

    @GetMapping
    public ApiResponse<PageResponse<AdminAuctionItemResponse>> getAuctions(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) AuctionStatus status,
            @RequestParam(required = false) Long sellerId,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(adminAuctionService.getAuctions(CurrentUser.of(userDetails), keyword, status, sellerId, pageable));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminAuctionDetailResponse> getAuctionById(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id
    ) {
        return ApiResponse.ok(adminAuctionService.getAuctionById(CurrentUser.of(userDetails), id));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<AdminAuctionDetailResponse> cancelAuction(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody AdminCancelAuctionRequest request
    ) {
        return ApiResponse.ok(adminAuctionService.cancelAuction(CurrentUser.of(userDetails), id, request));
    }
}
