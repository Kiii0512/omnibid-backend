package com.omnibid.dto.user;

import jakarta.validation.constraints.NotNull;

public record UpdateEmailPreferencesRequest(
        @NotNull(message = "Tùy chọn leaderEndingSoonEmail không được để trống")
        Boolean leaderEndingSoonEmail,

        @NotNull(message = "Tùy chọn watchlistOpeningSoonEmail không được để trống")
        Boolean watchlistOpeningSoonEmail,

        @NotNull(message = "Tùy chọn newReviewEmail không được để trống")
        Boolean newReviewEmail,

        @NotNull(message = "Tùy chọn savedSearchEmail không được để trống")
        Boolean savedSearchEmail
) {}
