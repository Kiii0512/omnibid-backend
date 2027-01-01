package com.omnibid.service;

import com.omnibid.dto.auction.AuctionDetailResponse;
import com.omnibid.dto.auction.RelistAuctionRequest;

public interface AuctionRelistService {

    AuctionDetailResponse relistAuction(Long sellerId, Long sourceAuctionId, RelistAuctionRequest request);
}
