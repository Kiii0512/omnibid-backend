package com.omnibid.controller.admin;

import com.omnibid.common.ApiResponse;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminHideReviewRequest;
import com.omnibid.dto.admin.AdminRestoreReviewRequest;
import com.omnibid.dto.admin.AdminReviewItemResponse;
import com.omnibid.enums.ReviewRole;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.admin.AdminReviewService;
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

@Tag(name = "Admin - Reviews", description = "Quản trị: kiểm duyệt ẩn/khôi phục đánh giá và đồng bộ điểm uy tín")
@RestController
@RequestMapping("/api/v1/admin/reviews")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminReviewController {

    private final AdminReviewService adminReviewService;

    @GetMapping
    @Operation(summary = "Danh sách đánh giá cho quản trị viên (bao gồm cả đánh giá đã bị ẩn)")
    public ApiResponse<PageResponse<AdminReviewItemResponse>> getReviews(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) ReviewRole role,
            @RequestParam(required = false) Boolean isHidden,
            @RequestParam(required = false) Integer rating,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long orderId,
            @RequestParam(required = false) Long revieweeId,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(adminReviewService.getReviews(
                CurrentUser.of(userDetails), role, isHidden, rating, keyword, orderId, revieweeId, pageable
        ));
    }

    @PostMapping("/{id}/hide")
    @Operation(summary = "Ẩn đánh giá vi phạm và tự động tính lại điểm uy tín tương ứng")
    public ApiResponse<AdminReviewItemResponse> hideReview(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody AdminHideReviewRequest request
    ) {
        return ApiResponse.ok(adminReviewService.hideReview(CurrentUser.of(userDetails), id, request.reason()));
    }

    @PostMapping("/{id}/restore")
    @Operation(summary = "Khôi phục đánh giá đã ẩn và tự động tính lại điểm uy tín tương ứng")
    public ApiResponse<AdminReviewItemResponse> restoreReview(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) AdminRestoreReviewRequest request
    ) {
        String note = request != null ? request.note() : null;
        return ApiResponse.ok(adminReviewService.restoreReview(CurrentUser.of(userDetails), id, note));
    }
}
