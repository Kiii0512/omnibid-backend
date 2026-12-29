package com.omnibid.service;

import com.omnibid.dto.bid.AutoBidRequest;
import com.omnibid.dto.bid.AutoBidResponse;
import com.omnibid.security.CurrentUser;

import java.util.Optional;

public interface AutoBidService {

    AutoBidResponse upsertAutoBid(Long auctionId, CurrentUser currentUser, AutoBidRequest request);

    Optional<AutoBidResponse> getMyAutoBid(Long auctionId, CurrentUser currentUser);

    void cancelAutoBid(Long auctionId, CurrentUser currentUser);
}
