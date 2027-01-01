package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.auction.PriceHistoryResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.PriceHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auctions", description = "Biểu đồ dây biến động giá phiên đấu giá")
@RestController
@RequestMapping("/api/v1/auctions")
@RequiredArgsConstructor
public class PriceHistoryController {

    private final PriceHistoryService priceHistoryService;

    @GetMapping("/{id}/price-history")
    @Operation(summary = "Lấy chuỗi lịch sử biến động giá (price-history) của phiên đấu giá")
    public ApiResponse<PriceHistoryResponse> getPriceHistory(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        CurrentUser currentUser = userDetails != null ? CurrentUser.of(userDetails) : null;
        return ApiResponse.ok(priceHistoryService.getPriceHistory(id, currentUser));
    }
}
