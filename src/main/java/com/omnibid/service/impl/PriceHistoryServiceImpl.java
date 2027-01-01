package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.MaskingUtils;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auction.PriceHistoryPoint;
import com.omnibid.dto.auction.PriceHistoryResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.PriceHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PriceHistoryServiceImpl implements PriceHistoryService {

    private final AuctionRepository auctionRepository;
    private final ProductRepository productRepository;
    private final BidRepository bidRepository;
    private final UserRepository userRepository;
    private final AppProperties appProperties;

    @Override
    @Transactional(readOnly = true)
    public PriceHistoryResponse getPriceHistory(Long auctionId, CurrentUser currentUser) {
        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        boolean isAdmin = currentUser != null && currentUser.isAdmin();
        if (!isAdmin && (product == null || product.getStatus() == ProductStatus.HIDDEN)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá");
        }

        List<Bid> bids = bidRepository.findByAuctionIdOrderByCreatedAtAscIdAsc(auctionId);
        int totalBidCount = bids.size();

        Map<Long, String> maskedBidders = loadMaskedBidders(bids);
        PriceHistoryPoint origin = new PriceHistoryPoint(
                0,
                auction.getStartPrice(),
                BigDecimal.ZERO,
                auction.getStartTime(),
                false,
                null
        );

        List<PriceHistoryPoint> bidPoints = new ArrayList<>(totalBidCount);
        BigDecimal prevAmount = auction.getStartPrice();
        for (int i = 0; i < totalBidCount; i++) {
            Bid bid = bids.get(i);
            BigDecimal delta = bid.getAmount().subtract(prevAmount);
            bidPoints.add(new PriceHistoryPoint(
                    i + 1,
                    bid.getAmount(),
                    delta,
                    bid.getCreatedAt(),
                    bid.isAuto(),
                    maskedBidders.getOrDefault(bid.getBidderId(), "***")
            ));
            prevAmount = bid.getAmount();
        }

        int maxPoints = Math.max(5, appProperties.getAuction().getPriceHistoryMaxPoints());
        boolean sampled = totalBidCount > maxPoints;
        List<PriceHistoryPoint> finalPoints = new ArrayList<>(Math.min(totalBidCount, maxPoints) + 1);
        finalPoints.add(origin);

        if (!sampled) {
            finalPoints.addAll(bidPoints);
        } else {
            for (int idx : downsampleIndices(bidPoints, maxPoints)) {
                finalPoints.add(bidPoints.get(idx));
            }
        }

        return new PriceHistoryResponse(
                auction.getId(),
                auction.getStartPrice(),
                auction.getCurrentPrice(),
                auction.getStartTime(),
                auction.getOriginalEndTime(),
                auction.getEndTime(),
                auction.getExtensionCount(),
                totalBidCount,
                sampled,
                finalPoints
        );
    }

    private TreeSet<Integer> downsampleIndices(List<PriceHistoryPoint> bidPoints, int maxBidPoints) {
        int n = bidPoints.size();
        TreeSet<Integer> selected = new TreeSet<>();
        selected.add(0);
        selected.add(n - 1);

        int jumpQuota = Math.min(Math.max(1, maxBidPoints / 4), Math.max(0, maxBidPoints - selected.size()));
        List<Integer> middleIndices = new ArrayList<>(Math.max(0, n - 2));
        for (int i = 1; i < n - 1; i++) {
            middleIndices.add(i);
        }
        middleIndices.sort(Comparator.<Integer, BigDecimal>comparing(i -> bidPoints.get(i).delta()).reversed()
                .thenComparingInt(Integer::intValue));

        int addedJumps = 0;
        for (int idx : middleIndices) {
            if (addedJumps >= jumpQuota) {
                break;
            }
            if (selected.add(idx)) {
                addedJumps++;
            }
        }

        int remainingSlots = maxBidPoints - selected.size();
        if (remainingSlots > 0) {
            List<Integer> remaining = new ArrayList<>(n - selected.size());
            for (int i = 1; i < n - 1; i++) {
                if (!selected.contains(i)) {
                    remaining.add(i);
                }
            }
            if (remaining.size() <= remainingSlots) {
                selected.addAll(remaining);
            } else {
                double step = (double) (remaining.size() - 1) / Math.max(1, remainingSlots - 1);
                for (int k = 0; k < remainingSlots; k++) {
                    int pos = Math.min(remaining.size() - 1, (int) Math.round(k * step));
                    selected.add(remaining.get(pos));
                }
                for (int candidate : remaining) {
                    if (selected.size() >= maxBidPoints) {
                        break;
                    }
                    selected.add(candidate);
                }
            }
        }

        return selected;
    }

    private Map<Long, String> loadMaskedBidders(List<Bid> bids) {
        if (bids.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> bidderIds = bids.stream().map(Bid::getBidderId).collect(Collectors.toSet());
        return userRepository.findAllById(bidderIds).stream()
                .collect(Collectors.toMap(User::getId, u -> MaskingUtils.maskName(u.getFullName()), (a, b) -> a));
    }
}
