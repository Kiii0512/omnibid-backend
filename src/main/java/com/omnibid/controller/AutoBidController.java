package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.bid.AutoBidRequest;
import com.omnibid.dto.bid.AutoBidResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.AutoBidService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Auto-Bid", description = "Đặt giá tự động (Proxy Bidding) với giá trần bí mật")
@RestController
@RequestMapping("/api/v1/auctions/{id}/auto-bid")
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER')")
public class AutoBidController {

    private final AutoBidService autoBidService;

    @PutMapping
    @Operation(summary = "Thiết lập hoặc cập nhật giá trần tự động (Proxy Bid)", description = "Giá trần bí mật của người đặt; hệ thống tự động đẩy giá tối thiểu cần thiết để giữ vị trí dẫn đầu.")
    public ApiResponse<AutoBidResponse> upsertAutoBid(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody AutoBidRequest request
    ) {
        return ApiResponse.ok(autoBidService.upsertAutoBid(id, CurrentUser.of(userDetails), request));
    }

    @GetMapping("/me")
    @Operation(summary = "Xem cấu hình auto-bid của chính mình trên phiên", description = "Trả 204 No Content nếu người dùng chưa thiết lập auto-bid trên phiên này.")
    public ResponseEntity<ApiResponse<AutoBidResponse>> getMyAutoBid(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return autoBidService.getMyAutoBid(id, CurrentUser.of(userDetails))
                .map(res -> ResponseEntity.ok(ApiResponse.ok(res)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @DeleteMapping
    @Operation(summary = "Hủy auto-bid đang hoạt động của chính mình", description = "Chuyển trạng thái sang CANCELLED; giữ nguyên toàn bộ lượt đặt giá đã phát sinh trước đó.")
    public ResponseEntity<Void> cancelAutoBid(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        autoBidService.cancelAutoBid(id, CurrentUser.of(userDetails));
        return ResponseEntity.noContent().build();
    }
}
