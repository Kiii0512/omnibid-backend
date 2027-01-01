package com.omnibid.dto.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.enums.ReviewRole;

import java.time.Instant;

public record ReviewResponse(
        Long id,
        Long orderId,
        Long reviewerId,
        String reviewerName,
        Long revieweeId,
        ReviewRole reviewRole,
        int rating,
        String comment,
        Instant editedAt,
        @JsonProperty("isHidden")
        boolean isHidden,
        Instant createdAt,
        Instant updatedAt
) {}
