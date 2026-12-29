package com.omnibid.dto.strike;

import com.omnibid.enums.UserStatus;

import java.time.Instant;
import java.util.List;

public record UserStrikesOverviewResponse(
        int warningCount,
        int maxWarningsBeforeBan,
        UserStatus status,
        Instant bannedAt,
        String banReason,
        List<UserStrikeResponse> strikes
) {
}
