package com.omnibid.dto.bid;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

public record PlaceBidResponse(
        Long bidId,
        Long auctionId,
        BigDecimal amount,
        BigDecimal submittedAmount,
        BigDecimal currentPrice,
        int bidCount,
        BigDecimal minNextBid,
        boolean leading,
        boolean wasAutoOutbid,
        Instant endTime,
        int extensionCount,
        boolean wasExtended,
        @JsonProperty("isAuto")
        boolean isAuto
) {
    public PlaceBidResponse(
            Long bidId,
            Long auctionId,
            BigDecimal amount,
            BigDecimal currentPrice,
            int bidCount,
            BigDecimal minNextBid
    ) {
        this(bidId, auctionId, amount, amount, currentPrice, bidCount, minNextBid,
                true, false, null, 0, false, false);
    }
}
