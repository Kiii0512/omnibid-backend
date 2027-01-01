package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.auction.AuctionDetailResponse;
import com.omnibid.dto.auction.RelistAuctionRequest;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.AuctionRelistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auctions", description = "Đăng lại nhanh phiên đấu giá")
@RestController
@RequestMapping("/api/v1/auctions")
@RequiredArgsConstructor
public class AuctionRelistController {

    private final AuctionRelistService auctionRelistService;

    @PostMapping("/{id}/relist")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Đăng lại nhanh phiên đấu giá từ phiên UNSOLD/CANCELLED hoặc ENDED có đơn quá hạn/hủy")
    public ApiResponse<AuctionDetailResponse> relistAuction(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody(required = false) RelistAuctionRequest request
    ) {
        return ApiResponse.ok(auctionRelistService.relistAuction(CurrentUser.of(userDetails).id(), id, request));
    }
}
