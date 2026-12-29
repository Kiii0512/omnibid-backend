package com.omnibid.dto.bid;

import com.omnibid.enums.AutoBidStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record AutoBidResponse(
        Long id,
        Long auctionId,
        BigDecimal maxAmount,
        AutoBidStatus status,
        boolean active,
        boolean leading,
        BigDecimal currentPrice,
        BigDecimal minNextBid,
        int bidCount,
        Instant endTime,
        int extensionCount,
        boolean wasExtended,
        BigDecimal lastAutoBidAmount,
        Instant lastAutoBidAt,
        Instant createdAt,
        Instant updatedAt
) {
}
