package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.auction.AuctionSummaryResponse;
import com.omnibid.dto.review.ReviewSummaryPageResponse;
import com.omnibid.dto.shop.ShopBannerResponse;
import com.omnibid.dto.shop.ShopResponse;
import com.omnibid.dto.shop.UpdateShopRequest;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.ShopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Shops", description = "Gian hàng người bán và quản lý gian hàng cá nhân")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ShopController {

    private final ShopService shopService;

    @GetMapping("/shops")
    @Operation(summary = "Danh sách gian hàng công khai, hỗ trợ tìm kiếm và sắp xếp theo điểm uy tín")
    public ApiResponse<PageResponse<ShopResponse>> getPublicShops(
            @RequestParam(required = false) String keyword,
            @PageableDefault(size = 12, sort = "weightedScore", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(shopService.getPublicShops(keyword, pageable));
    }

    @GetMapping("/shops/{slugOrId}")
    @Operation(summary = "Chi tiết gian hàng công khai theo slug hoặc ID")
    public ApiResponse<ShopResponse> getPublicShop(@PathVariable String slugOrId) {
        return ApiResponse.ok(shopService.getPublicShop(slugOrId));
    }

    @GetMapping("/shops/{slugOrId}/auctions")
    @Operation(summary = "Danh sách phiên đấu giá công khai thuộc gian hàng")
    public ApiResponse<PageResponse<AuctionSummaryResponse>> getShopAuctions(
            @PathVariable String slugOrId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) AuctionStatus status,
            @PageableDefault(size = 10, sort = "endTime", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        Long viewerId = userDetails != null ? userDetails.getId() : null;
        return ApiResponse.ok(shopService.getShopAuctions(slugOrId, status, viewerId, pageable));
    }

    @GetMapping("/shops/{slugOrId}/reviews")
    @Operation(summary = "Danh sách đánh giá công khai của gian hàng kèm tổng hợp điểm sao")
    public ApiResponse<ReviewSummaryPageResponse> getShopReviews(
            @PathVariable String slugOrId,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(shopService.getShopReviews(slugOrId, pageable));
    }

    @GetMapping("/me/shop")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Lấy thông tin gian hàng của tôi (tự tạo mặc định nếu chưa có)")
    public ApiResponse<ShopResponse> getMyShop(@AuthenticationPrincipal CustomUserDetails userDetails) {
        return ApiResponse.ok(shopService.getMyShop(CurrentUser.of(userDetails).id()));
    }

    @PutMapping("/me/shop")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Cập nhật tên, slug và mô tả gian hàng của tôi")
    public ApiResponse<ShopResponse> updateMyShop(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody UpdateShopRequest request
    ) {
        return ApiResponse.ok(shopService.updateMyShop(CurrentUser.of(userDetails).id(), request));
    }

    @PostMapping(value = "/me/shop/banner", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Tải ảnh bìa gian hàng lên Cloudinary")
    public ApiResponse<ShopBannerResponse> uploadShopBanner(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestPart(value = "file", required = false) MultipartFile file
    ) {
        return ApiResponse.ok(shopService.updateShopBanner(CurrentUser.of(userDetails).id(), file));
    }
}
