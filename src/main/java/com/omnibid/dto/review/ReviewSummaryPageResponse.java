package com.omnibid.dto.review;

import com.omnibid.common.PageResponse;

import java.math.BigDecimal;
import java.util.Map;

public record ReviewSummaryPageResponse(
        BigDecimal ratingAvg,
        int ratingCount,
        BigDecimal weightedScore,
        Map<Integer, Long> ratingBreakdown,
        PageResponse<ReviewResponse> reviews
) {}
