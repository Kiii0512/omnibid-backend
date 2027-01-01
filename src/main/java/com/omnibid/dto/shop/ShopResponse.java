package com.omnibid.dto.shop;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.enums.SellerTier;

import java.math.BigDecimal;
import java.time.Instant;

public record ShopResponse(
        Long id,
        Long ownerId,
        String ownerName,
        String ownerAvatarUrl,
        String shopName,
        String slug,
        String description,
        String bannerUrl,
        BigDecimal ratingAvg,
        int ratingCount,
        BigDecimal weightedScore,
        int completedOrdersCount,
        SellerTier sellerTier,
        long activeAuctionCount,
        @JsonProperty("isActive")
        boolean isActive,
        Instant createdAt
) {}
