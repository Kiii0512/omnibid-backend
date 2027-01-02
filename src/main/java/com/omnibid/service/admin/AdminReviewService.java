package com.omnibid.service.admin;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminReviewItemResponse;
import com.omnibid.enums.ReviewRole;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

public interface AdminReviewService {

    PageResponse<AdminReviewItemResponse> getReviews(
            CurrentUser admin,
            ReviewRole role,
            Boolean isHidden,
            Integer rating,
            String keyword,
            Long orderId,
            Long revieweeId,
            Pageable pageable
    );

    AdminReviewItemResponse hideReview(CurrentUser admin, Long reviewId, String reason);

    AdminReviewItemResponse restoreReview(CurrentUser admin, Long reviewId, String note);
}
