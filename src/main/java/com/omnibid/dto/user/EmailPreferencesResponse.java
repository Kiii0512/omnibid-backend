package com.omnibid.dto.user;

import java.time.Instant;

public record EmailPreferencesResponse(
        boolean leaderEndingSoonEmail,
        boolean watchlistOpeningSoonEmail,
        boolean newReviewEmail,
        boolean savedSearchEmail,
        Instant updatedAt
) {}
