package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.review.CreateReviewRequest;
import com.omnibid.dto.review.OrderReviewsResponse;
import com.omnibid.dto.review.ReviewResponse;
import com.omnibid.dto.review.ReviewSummaryPageResponse;
import com.omnibid.dto.review.UpdateReviewRequest;
import com.omnibid.enums.ReviewRole;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Reviews", description = "Đánh giá uy tín 2 chiều sau khi đơn hàng hoàn tất")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @PostMapping("/orders/{orderId}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Gửi đánh giá cho đơn hàng đã hoàn tất (người mua hoặc người bán)")
    public ApiResponse<ReviewResponse> createReview(
            @PathVariable Long orderId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateReviewRequest request
    ) {
        return ApiResponse.ok(reviewService.createReview(CurrentUser.of(userDetails), orderId, request));
    }

    @PutMapping("/reviews/{id}")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Sửa đánh giá của chính mình (tối đa 1 lần trong cửa sổ cho phép)")
    public ApiResponse<ReviewResponse> updateReview(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody UpdateReviewRequest request
    ) {
        return ApiResponse.ok(reviewService.updateReview(CurrentUser.of(userDetails), id, request));
    }

    @GetMapping("/orders/{orderId}/reviews")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @Operation(summary = "Xem đánh giá của đơn hàng (người mua, người bán hoặc quản trị viên)")
    public ApiResponse<OrderReviewsResponse> getOrderReviews(
            @PathVariable Long orderId,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(reviewService.getOrderReviews(CurrentUser.of(userDetails), orderId));
    }

    @GetMapping("/users/{userId}/reviews")
    @Operation(summary = "Xem danh sách đánh giá công khai của người dùng (mặc định vai trò người mua)")
    public ApiResponse<ReviewSummaryPageResponse> getPublicUserReviews(
            @PathVariable Long userId,
            @RequestParam(defaultValue = "SELLER_TO_BUYER") ReviewRole role,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(reviewService.getPublicUserReviews(userId, role, pageable));
    }
}
