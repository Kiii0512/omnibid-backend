package com.omnibid.service;

import com.omnibid.dto.review.CreateReviewRequest;
import com.omnibid.dto.review.OrderReviewsResponse;
import com.omnibid.dto.review.ReviewResponse;
import com.omnibid.dto.review.ReviewSummaryPageResponse;
import com.omnibid.dto.review.UpdateReviewRequest;
import com.omnibid.enums.ReviewRole;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

public interface ReviewService {

    ReviewResponse createReview(CurrentUser currentUser, Long orderId, CreateReviewRequest request);

    ReviewResponse updateReview(CurrentUser currentUser, Long reviewId, UpdateReviewRequest request);

    OrderReviewsResponse getOrderReviews(CurrentUser currentUser, Long orderId);

    ReviewSummaryPageResponse getPublicUserReviews(Long userId, ReviewRole role, Pageable pageable);

    void recomputeStatsForRole(Long revieweeId, ReviewRole role);
}
