package com.omnibid.dto.admin;

import com.omnibid.enums.AnomalySeverity;
import com.omnibid.enums.AnomalyType;
import com.omnibid.enums.AuctionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AdminAnomaliesResponse(
        Instant generatedAt,
        int totalFlagged,
        int highCount,
        int mediumCount,
        int lowCount,
        List<AnomalyItem> items
) {
    public record AnomalySignal(
            AnomalyType type,
            AnomalySeverity severity,
            String label,
            String detail
    ) {}

    public record AnomalyItem(
            Long auctionId,
            Long productId,
            String productTitle,
            Long sellerId,
            String sellerName,
            AuctionStatus status,
            BigDecimal startPrice,
            BigDecimal currentPrice,
            int bidCount,
            int extensionCount,
            Instant endTime,
            AnomalySeverity severity,
            int score,
            List<AnomalySignal> signals
    ) {}
}
