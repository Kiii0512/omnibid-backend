package com.omnibid.dto.strike;

import com.omnibid.entity.UserStrike;
import com.omnibid.enums.StrikeReasonCode;

import java.time.Instant;

public record UserStrikeResponse(
        Long id,
        Long userId,
        Long orderId,
        Long auctionId,
        StrikeReasonCode reasonCode,
        String reasonDetail,
        Long createdBy,
        Instant revokedAt,
        Long revokedBy,
        String revokeReason,
        Instant createdAt
) {
    public static UserStrikeResponse from(UserStrike strike) {
        return new UserStrikeResponse(
                strike.getId(),
                strike.getUserId(),
                strike.getOrderId(),
                strike.getAuctionId(),
                strike.getReasonCode(),
                strike.getReasonDetail(),
                strike.getCreatedBy(),
                strike.getRevokedAt(),
                strike.getRevokedBy(),
                strike.getRevokeReason(),
                strike.getCreatedAt()
        );
    }
}
