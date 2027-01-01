package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.auction.AuctionSummaryResponse;
import com.omnibid.dto.watchlist.WatchlistResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.WatchlistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Watchlist", description = "Theo dõi phiên đấu giá và nhắc trước giờ mở/đóng phiên")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class WatchlistController {

    private final WatchlistService watchlistService;

    @PutMapping("/auctions/{id}/watch")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Theo dõi phiên đấu giá đang mở hoặc sắp mở (idempotent)")
    public ApiResponse<WatchlistResponse> watchAuction(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(watchlistService.watchAuction(CurrentUser.of(userDetails).id(), id));
    }

    @DeleteMapping("/auctions/{id}/watch")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Bỏ theo dõi phiên đấu giá (idempotent)")
    public ApiResponse<WatchlistResponse> unwatchAuction(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(watchlistService.unwatchAuction(CurrentUser.of(userDetails).id(), id));
    }

    @GetMapping("/me/watchlist")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Danh sách phiên đấu giá đang theo dõi (ưu tiên ACTIVE -> SCHEDULED -> còn lại)")
    public ApiResponse<PageResponse<AuctionSummaryResponse>> getMyWatchlist(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(size = 12) Pageable pageable
    ) {
        return ApiResponse.ok(watchlistService.getMyWatchlist(CurrentUser.of(userDetails).id(), pageable));
    }
}
