package com.omnibid.service;

import com.omnibid.dto.auction.PriceHistoryResponse;
import com.omnibid.security.CurrentUser;

public interface PriceHistoryService {

    PriceHistoryResponse getPriceHistory(Long auctionId, CurrentUser currentUser);
}
