package com.omnibid.dto.review;

import java.util.List;

public record OrderReviewsResponse(
        Long orderId,
        boolean canReview,
        ReviewResponse myReview,
        ReviewResponse counterpartyReview,
        List<ReviewResponse> reviews
) {}
