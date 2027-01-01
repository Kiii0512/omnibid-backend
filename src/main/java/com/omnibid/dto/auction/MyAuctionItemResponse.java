package com.omnibid.dto.auction;

import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ReserveStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record MyAuctionItemResponse(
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
        BigDecimal reservePrice,
        Long orderId,
        Long relistedFromAuctionId
) {
    public MyAuctionItemResponse(
            Long id, Long productId, String title, String primaryImageUrl, Long categoryId,
            String categoryName, String customCategoryName, AuctionStatus status,
            BigDecimal startPrice, BigDecimal currentPrice, BigDecimal minNextBid, int bidCount,
            ReserveStatus reserveStatus, Instant startTime, Instant endTime, Instant createdAt,
            BigDecimal reservePrice, Long orderId
    ) {
        this(id, productId, title, primaryImageUrl, categoryId, categoryName, customCategoryName,
                status, startPrice, currentPrice, minNextBid, bidCount, reserveStatus,
                startTime, endTime, createdAt, reservePrice, orderId, null);
    }
}
