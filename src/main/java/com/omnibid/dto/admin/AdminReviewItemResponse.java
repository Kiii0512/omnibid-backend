package com.omnibid.dto.admin;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.enums.ReviewRole;

import java.time.Instant;

public record AdminReviewItemResponse(
        Long id,
        Long orderId,
        Long reviewerId,
        String reviewerName,
        Long revieweeId,
        String revieweeName,
        ReviewRole reviewRole,
        int rating,
        String comment,
        Instant editedAt,
        @JsonProperty("isHidden")
        boolean isHidden,
        String hiddenReason,
        Instant createdAt,
        Instant updatedAt
) {}
