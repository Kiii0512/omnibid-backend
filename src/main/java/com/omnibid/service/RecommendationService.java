package com.omnibid.service;

import com.omnibid.dto.auction.RecommendedAuctionResponse;
import com.omnibid.security.CurrentUser;

public interface RecommendationService {

    void recordView(Long auctionId, CurrentUser currentUser);

    RecommendedAuctionResponse getRecommendedAuctions(CurrentUser currentUser, int limit, Long seed);
}
