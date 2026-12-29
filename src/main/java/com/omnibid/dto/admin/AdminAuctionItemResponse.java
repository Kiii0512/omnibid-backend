package com.omnibid.dto.admin;

import com.omnibid.dto.user.UserRef;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ReserveStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record AdminAuctionItemResponse(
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
        UserRef seller,
        BigDecimal reservePrice
) {}
