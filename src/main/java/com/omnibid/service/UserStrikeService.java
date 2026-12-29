package com.omnibid.service;

import com.omnibid.dto.strike.UserStrikeResponse;
import com.omnibid.dto.strike.UserStrikesOverviewResponse;
import com.omnibid.enums.StrikeReasonCode;
import com.omnibid.security.CurrentUser;

import java.util.Optional;

public interface UserStrikeService {

    Optional<UserStrikeResponse> recordAutoStrike(
            Long userId,
            Long orderId,
            Long auctionId,
            StrikeReasonCode reasonCode,
            String reasonDetail
    );

    UserStrikesOverviewResponse getMyStrikes(Long userId);

    UserStrikesOverviewResponse getUserStrikesForAdmin(CurrentUser admin, Long userId);

    UserStrikeResponse addManualStrike(CurrentUser admin, Long userId, String reasonDetail);

    UserStrikeResponse revokeStrike(CurrentUser admin, Long userId, Long strikeId, String revokeReason);
}
