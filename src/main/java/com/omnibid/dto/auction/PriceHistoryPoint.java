package com.omnibid.dto.auction;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

public record PriceHistoryPoint(
        int seq,
        BigDecimal amount,
        BigDecimal delta,
        Instant createdAt,
        @JsonProperty("isAuto")
        boolean isAuto,
        String maskedBidder
) {}
