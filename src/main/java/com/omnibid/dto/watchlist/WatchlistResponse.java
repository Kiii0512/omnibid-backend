package com.omnibid.dto.watchlist;

import com.fasterxml.jackson.annotation.JsonProperty;

public record WatchlistResponse(
        Long auctionId,
        @JsonProperty("isWatching")
        boolean isWatching,
        int watchCount
) {}
