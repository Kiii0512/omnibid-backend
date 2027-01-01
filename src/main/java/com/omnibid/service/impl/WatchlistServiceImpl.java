package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.auction.AuctionSummaryResponse;
import com.omnibid.dto.watchlist.WatchlistResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Product;
import com.omnibid.entity.Watchlist;
import com.omnibid.enums.ProductStatus;
import com.omnibid.mapper.AuctionMapper;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.WatchlistRepository;
import com.omnibid.service.WatchlistService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WatchlistServiceImpl implements WatchlistService {

    private final WatchlistRepository watchlistRepository;
    private final AuctionRepository auctionRepository;
    private final ProductRepository productRepository;
    private final AuctionMapper auctionMapper;

    @Override
    @Transactional(noRollbackFor = DataIntegrityViolationException.class)
    public WatchlistResponse watchAuction(Long userId, Long auctionId) {
        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        if (product == null || product.getStatus() == ProductStatus.HIDDEN) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá");
        }

        if (auction.getSellerId().equals(userId)) {
            throw new BusinessException(ErrorCode.SELF_WATCH_NOT_ALLOWED);
        }

        if (!auction.isOpen()) {
            throw new BusinessException(ErrorCode.AUCTION_NOT_WATCHABLE);
        }

        if (watchlistRepository.existsByUserIdAndAuctionId(userId, auctionId)) {
            return new WatchlistResponse(auctionId, true, auction.getWatchCount());
        }

        try {
            watchlistRepository.saveAndFlush(Watchlist.builder()
                    .userId(userId)
                    .auctionId(auctionId)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            int latestCount = auctionRepository.findById(auctionId)
                    .map(Auction::getWatchCount)
                    .orElse(auction.getWatchCount());
            return new WatchlistResponse(auctionId, true, latestCount);
        }

        auctionRepository.incrementWatchCount(auctionId);
        return new WatchlistResponse(auctionId, true, auction.getWatchCount() + 1);
    }

    @Override
    @Transactional
    public WatchlistResponse unwatchAuction(Long userId, Long auctionId) {
        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        int deleted = watchlistRepository.deleteByUserIdAndAuctionId(userId, auctionId);
        if (deleted > 0) {
            auctionRepository.decrementWatchCount(auctionId);
            return new WatchlistResponse(auctionId, false, Math.max(0, auction.getWatchCount() - 1));
        }
        return new WatchlistResponse(auctionId, false, auction.getWatchCount());
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AuctionSummaryResponse> getMyWatchlist(Long userId, Pageable pageable) {
        Pageable unsortedPageable = pageable.isPaged()
                ? PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())
                : Pageable.unpaged();
        Page<Auction> page = watchlistRepository.findWatchedAuctionsPrioritized(userId, unsortedPageable);
        return auctionMapper.toSummaryPage(page, userId);
    }
}
