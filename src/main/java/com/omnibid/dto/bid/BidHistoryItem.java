package com.omnibid.dto.bid;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

public record BidHistoryItem(
        Long id,
        BigDecimal amount,
        String bidderName,
        Instant createdAt,
        @JsonProperty("isAuto")
        boolean isAuto
) {
    public BidHistoryItem(Long id, BigDecimal amount, String bidderName, Instant createdAt) {
        this(id, amount, bidderName, createdAt, false);
    }
}
