package com.omnibid.dto.auction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PriceHistoryResponse(
        Long auctionId,
        BigDecimal startingPrice,
        BigDecimal currentPrice,
        Instant startTime,
        Instant originalEndTime,
        Instant endTime,
        int extensionCount,
        int totalBidCount,
        boolean sampled,
        List<PriceHistoryPoint> points
) {}
