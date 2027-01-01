package com.omnibid.dto.auction;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ReserveStatus;
import com.omnibid.enums.SellerTier;

import java.math.BigDecimal;
import java.time.Instant;

public record AuctionSummaryResponse(
        Long id,
        Long productId,
        String title,
        String primaryImageUrl,
        Long categoryId,
        String categoryName,
        String customCategoryName,
        AuctionStatus status,
        BigDecimal startPrice,
        BigDecimal currentPrice,
        BigDecimal minNextBid,
        int bidCount,
        ReserveStatus reserveStatus,
        Instant startTime,
        Instant endTime,
        Instant createdAt,
        String shopSlug,
        String shopName,
        BigDecimal sellerRatingAvg,
        int sellerRatingCount,
        BigDecimal sellerWeightedScore,
        SellerTier sellerTier,
        int watchCount,
        @JsonProperty("isWatching")
        boolean isWatching
) {
    public AuctionSummaryResponse(
            Long id,
            Long productId,
            String title,
            String primaryImageUrl,
            Long categoryId,
            String categoryName,
            String customCategoryName,
            AuctionStatus status,
            BigDecimal startPrice,
            BigDecimal currentPrice,
            BigDecimal minNextBid,
            int bidCount,
            ReserveStatus reserveStatus,
            Instant startTime,
            Instant endTime,
            Instant createdAt
    ) {
        this(id, productId, title, primaryImageUrl, categoryId, categoryName, customCategoryName,
                status, startPrice, currentPrice, minNextBid, bidCount, reserveStatus,
                startTime, endTime, createdAt,
                null, null, BigDecimal.ZERO.setScale(2), 0, BigDecimal.ZERO.setScale(3),
                SellerTier.NEW, 0, false);
    }
}
