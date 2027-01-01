package com.omnibid.dto.auction;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.dto.product.ProductImageResponse;
import com.omnibid.dto.user.UserRef;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ProductCondition;
import com.omnibid.enums.ReserveStatus;
import com.omnibid.enums.SellerTier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AuctionDetailResponse(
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
        String description,
        ProductCondition condition,
        List<ProductImageResponse> images,
        BigDecimal bidIncrement,
        UserRef seller,
        String highestBidderName,
        boolean viewerIsSeller,
        boolean viewerIsLeading,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal reservePrice,
        String winnerName,
        BigDecimal finalPrice,
        Instant closedAt,
        String cancelReason,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long orderId,
        int extensionCount,
        Instant originalEndTime,
        String shopSlug,
        String shopName,
        BigDecimal sellerRatingAvg,
        int sellerRatingCount,
        BigDecimal sellerWeightedScore,
        SellerTier sellerTier,
        int watchCount,
        @JsonProperty("isWatching")
        boolean isWatching,
        Long relistedFromAuctionId
) {
    public AuctionDetailResponse(
            Long id, Long productId, String title, String primaryImageUrl, Long categoryId,
            String categoryName, String customCategoryName, AuctionStatus status,
            BigDecimal startPrice, BigDecimal currentPrice, BigDecimal minNextBid, int bidCount,
            ReserveStatus reserveStatus, Instant startTime, Instant endTime, Instant createdAt,
            String description, ProductCondition condition, List<ProductImageResponse> images,
            BigDecimal bidIncrement, UserRef seller, String highestBidderName,
            boolean viewerIsSeller, boolean viewerIsLeading, BigDecimal reservePrice,
            String winnerName, BigDecimal finalPrice, Instant closedAt, String cancelReason,
            Long orderId, int extensionCount, Instant originalEndTime
    ) {
        this(id, productId, title, primaryImageUrl, categoryId, categoryName, customCategoryName,
                status, startPrice, currentPrice, minNextBid, bidCount, reserveStatus,
                startTime, endTime, createdAt, description, condition, images, bidIncrement,
                seller, highestBidderName, viewerIsSeller, viewerIsLeading, reservePrice,
                winnerName, finalPrice, closedAt, cancelReason, orderId, extensionCount, originalEndTime,
                null, null, BigDecimal.ZERO.setScale(2), 0, BigDecimal.ZERO.setScale(3),
                SellerTier.NEW, 0, false, null);
    }
}
