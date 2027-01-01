package com.omnibid.service;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.auction.AuctionSummaryResponse;
import com.omnibid.dto.watchlist.WatchlistResponse;
import org.springframework.data.domain.Pageable;

public interface WatchlistService {

    WatchlistResponse watchAuction(Long userId, Long auctionId);

    WatchlistResponse unwatchAuction(Long userId, Long auctionId);

    PageResponse<AuctionSummaryResponse> getMyWatchlist(Long userId, Pageable pageable);
}
