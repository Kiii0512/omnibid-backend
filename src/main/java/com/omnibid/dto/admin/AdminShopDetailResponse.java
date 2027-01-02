package com.omnibid.dto.admin;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.enums.SellerTier;
import com.omnibid.enums.UserStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record AdminShopDetailResponse(
        Long id,
        Long ownerId,
        String ownerName,
        String ownerEmail,
        UserStatus ownerStatus,
        int ownerWarningCount,
        String shopName,
        String slug,
        String description,
        String bannerUrl,
        BigDecimal ratingAvg,
        int ratingCount,
        BigDecimal weightedScore,
        int completedOrdersCount,
        long openAuctionCount,
        SellerTier sellerTier,
        @JsonProperty("isActive")
        boolean isActive,
        String deactivatedReason,
        Instant deactivatedAt,
        Instant createdAt
) {}
