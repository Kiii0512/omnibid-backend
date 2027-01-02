package com.omnibid.service.admin.impl;

import com.omnibid.dto.admin.AdminAnomaliesResponse;
import com.omnibid.dto.admin.AdminAnomaliesResponse.AnomalyItem;
import com.omnibid.dto.admin.AdminAnomaliesResponse.AnomalySignal;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AnomalySeverity;
import com.omnibid.enums.AnomalyType;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.AdminAnomalyService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminAnomalyServiceImpl implements AdminAnomalyService {

    private static final int SCAN_LIMIT = 300;
    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;

    private final AuctionRepository auctionRepository;
    private final BidRepository bidRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public AdminAnomaliesResponse detectAnomalies(
            CurrentUser admin,
            AnomalyType type,
            AnomalySeverity minSeverity,
            Integer limit
    ) {
        AdminServiceSupport.requireAdmin(admin);

        Instant now = Instant.now(clock);
        int effectiveLimit = (limit == null || limit <= 0) ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);

        List<Auction> scanned = auctionRepository.findRecentForAnomalyScan(PageRequest.of(0, SCAN_LIMIT));
        if (scanned.isEmpty()) {
            return new AdminAnomaliesResponse(now, 0, 0, 0, 0, List.of());
        }

        List<Long> auctionIds = scanned.stream().map(Auction::getId).toList();
        Set<Long> productIds = scanned.stream().map(Auction::getProductId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> sellerIds = scanned.stream().map(Auction::getSellerId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, Auction> auctionsById = scanned.stream()
                .collect(Collectors.toMap(Auction::getId, Function.identity(), (a, b) -> a));
        Map<Long, List<Bid>> bidsByAuction = bidRepository.findByAuctionIdInOrderByCreatedAtAscIdAsc(auctionIds).stream()
                .collect(Collectors.groupingBy(Bid::getAuctionId));
        Map<Long, Long> cancelledByProduct = toCountMap(auctionRepository.countCancelledByProductIds(productIds));
        Map<Long, Long> recentCancelledBySeller = toCountMap(
                auctionRepository.countRecentCancelledBySellerIds(sellerIds, now.minus(Duration.ofDays(30)))
        );
        Map<Long, Product> products = productIds.isEmpty()
                ? Collections.emptyMap()
                : productRepository.findAllById(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Function.identity(), (a, b) -> a));
        Map<Long, User> sellers = sellerIds.isEmpty()
                ? Collections.emptyMap()
                : userRepository.findAllById(sellerIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        List<AnomalyItem> flagged = new ArrayList<>();
        for (Auction auction : scanned) {
            List<Bid> bids = bidsByAuction.getOrDefault(auction.getId(), List.of());
            List<AnomalySignal> signals = evaluateAuction(
                    auction, bids, auctionsById, cancelledByProduct, recentCancelledBySeller
            );
            if (signals.isEmpty()) {
                continue;
            }
            if (type != null && signals.stream().noneMatch(s -> s.type() == type)) {
                continue;
            }
            AnomalySeverity highest = signals.stream()
                    .map(AnomalySignal::severity)
                    .max(Comparator.comparingInt(AnomalySeverity::rank))
                    .orElse(AnomalySeverity.LOW);
            if (minSeverity != null && highest.rank() < minSeverity.rank()) {
                continue;
            }

            int score = computeScore(signals);
            Product product = products.get(auction.getProductId());
            User seller = sellers.get(auction.getSellerId());
            int bidCount = auction.getBidCount() != null ? auction.getBidCount() : bids.size();

            flagged.add(new AnomalyItem(
                    auction.getId(),
                    auction.getProductId(),
                    product != null ? product.getTitle() : null,
                    auction.getSellerId(),
                    seller != null ? seller.getFullName() : null,
                    auction.getStatus(),
                    auction.getStartPrice(),
                    auction.getCurrentPrice(),
                    bidCount,
                    auction.getExtensionCount(),
                    auction.getEndTime(),
                    highest,
                    score,
                    signals
            ));
        }

        flagged.sort(Comparator.comparingInt((AnomalyItem i) -> i.severity().rank()).reversed()
                .thenComparing(Comparator.comparingInt(AnomalyItem::score).reversed())
                .thenComparing(AnomalyItem::endTime, Comparator.nullsLast(Comparator.reverseOrder())));

        int highCount = 0;
        int mediumCount = 0;
        int lowCount = 0;
        for (AnomalyItem item : flagged) {
            switch (item.severity()) {
                case HIGH -> highCount++;
                case MEDIUM -> mediumCount++;
                case LOW -> lowCount++;
            }
        }

        List<AnomalyItem> limited = flagged.size() > effectiveLimit
                ? flagged.subList(0, effectiveLimit)
                : flagged;

        return new AdminAnomaliesResponse(now, flagged.size(), highCount, mediumCount, lowCount, limited);
    }

    private List<AnomalySignal> evaluateAuction(
            Auction auction,
            List<Bid> bids,
            Map<Long, Auction> auctionsById,
            Map<Long, Long> cancelledByProduct,
            Map<Long, Long> recentCancelledBySeller
    ) {
        List<AnomalySignal> signals = new ArrayList<>();
        checkRapidPriceSpike(auction, bids, signals);
        checkHeavyExtension(auction, signals);
        checkBidderConcentration(auction, bids, signals);
        checkFrequentCancelOrRelist(auction, auctionsById, cancelledByProduct, recentCancelledBySeller, signals);
        return signals;
    }

    private void checkRapidPriceSpike(Auction auction, List<Bid> bids, List<AnomalySignal> signals) {
        int bidCount = auction.getBidCount() != null ? auction.getBidCount() : bids.size();
        double priceRatio = 0.0;
        if (bidCount >= 3 && auction.getStartPrice() != null
                && auction.getStartPrice().compareTo(BigDecimal.ZERO) > 0
                && auction.getCurrentPrice() != null) {
            priceRatio = auction.getCurrentPrice().doubleValue() / auction.getStartPrice().doubleValue();
        }

        double maxManualJumpMultiple = 0.0;
        if (!bids.isEmpty() && auction.getBidIncrement() != null
                && auction.getBidIncrement().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal prev = auction.getStartPrice() != null ? auction.getStartPrice() : BigDecimal.ZERO;
            double inc = auction.getBidIncrement().doubleValue();
            for (Bid bid : bids) {
                if (bid.getAmount() != null) {
                    if (!bid.isAuto()) {
                        double jump = bid.getAmount().subtract(prev).doubleValue() / inc;
                        if (jump > maxManualJumpMultiple) {
                            maxManualJumpMultiple = jump;
                        }
                    }
                    prev = bid.getAmount();
                }
            }
        }

        if (priceRatio >= 5.0 || maxManualJumpMultiple >= 20.0) {
            AnomalySeverity sev = (priceRatio >= 10.0 || maxManualJumpMultiple >= 40.0)
                    ? AnomalySeverity.HIGH
                    : AnomalySeverity.MEDIUM;
            String detail = String.format(
                    "Giá hiện tại gấp %.1fx giá khởi điểm; bước nhảy thủ công lớn nhất gấp %.1fx bước giá.",
                    priceRatio, maxManualJumpMultiple
            );
            signals.add(new AnomalySignal(AnomalyType.RAPID_PRICE_SPIKE, sev, "Giá tăng đột biến", detail));
        }
    }

    private void checkHeavyExtension(Auction auction, List<AnomalySignal> signals) {
        int ext = auction.getExtensionCount();
        if (ext >= 3) {
            AnomalySeverity sev = ext >= 6 ? AnomalySeverity.HIGH : AnomalySeverity.MEDIUM;
            signals.add(new AnomalySignal(
                    AnomalyType.HEAVY_EXTENSION,
                    sev,
                    "Gia hạn phút chót liên tục",
                    "Phiên đã bị gia hạn anti-sniping " + ext + " lần liên tiếp."
            ));
        }
    }

    private void checkBidderConcentration(Auction auction, List<Bid> bids, List<AnomalySignal> signals) {
        int totalBids = bids.size();
        if (totalBids < 6) {
            return;
        }
        Map<Long, Integer> countsByBidder = new HashMap<>();
        int autoCount = 0;
        for (Bid b : bids) {
            countsByBidder.merge(b.getBidderId(), 1, Integer::sum);
            if (b.isAuto()) {
                autoCount++;
            }
        }

        List<Map.Entry<Long, Integer>> ranked = countsByBidder.entrySet().stream()
                .sorted(Map.Entry.<Long, Integer>comparingByValue().reversed())
                .toList();

        double top1Share = (double) ranked.get(0).getValue() / totalBids;
        double top2Share = ranked.size() >= 2
                ? (double) (ranked.get(0).getValue() + ranked.get(1).getValue()) / totalBids
                : top1Share;

        int manualAlternations = 0;
        if (ranked.size() >= 2) {
            Long b1 = ranked.get(0).getKey();
            Long b2 = ranked.get(1).getKey();
            Bid prevManual = null;
            for (Bid b : bids) {
                if (b.isAuto() || (!b.getBidderId().equals(b1) && !b.getBidderId().equals(b2))) {
                    continue;
                }
                if (prevManual != null && !prevManual.getBidderId().equals(b.getBidderId())) {
                    manualAlternations++;
                }
                prevManual = b;
            }
        }

        boolean singleDominant = top1Share >= 0.70;
        boolean manualPingPong = top2Share >= 0.90 && manualAlternations >= 4;
        if (!singleDominant && !manualPingPong) {
            return;
        }

        double autoShare = (double) autoCount / totalBids;
        AnomalySeverity sev;
        if (top1Share >= 0.85 || manualAlternations >= 6) {
            sev = autoShare >= 0.60 ? AnomalySeverity.MEDIUM : AnomalySeverity.HIGH;
        } else if (autoShare >= 0.50) {
            sev = AnomalySeverity.LOW;
        } else {
            sev = AnomalySeverity.MEDIUM;
        }

        String note = autoCount > 0
                ? " (lưu ý: có " + autoCount + "/" + totalBids + " lượt auto-bid hợp lệ cần kiểm tra bối cảnh)"
                : "";
        String detail = String.format(
                "Top 1 chiếm %.0f%%, Top 2 chiếm %.0f%% trong %d lượt đặt giá; %d lần đẩy tay xen kẽ%s.",
                top1Share * 100, top2Share * 100, totalBids, manualAlternations, note
        );
        signals.add(new AnomalySignal(AnomalyType.BIDDER_CONCENTRATION, sev, "Tập trung lượt đặt giá bất thường", detail));
    }

    private void checkFrequentCancelOrRelist(
            Auction auction,
            Map<Long, Auction> auctionsById,
            Map<Long, Long> cancelledByProduct,
            Map<Long, Long> recentCancelledBySeller,
            List<AnomalySignal> signals
    ) {
        long prodCancelled = cancelledByProduct.getOrDefault(auction.getProductId(), 0L);
        long sellerCancelled30d = recentCancelledBySeller.getOrDefault(auction.getSellerId(), 0L);
        int relistDepth = countRelistDepth(auction, auctionsById);

        if (prodCancelled >= 2 || relistDepth >= 2 || sellerCancelled30d >= 3) {
            AnomalySeverity sev = (prodCancelled >= 3 || relistDepth >= 3 || sellerCancelled30d >= 5)
                    ? AnomalySeverity.HIGH
                    : AnomalySeverity.MEDIUM;
            String detail = String.format(
                    "Sản phẩm đã hủy %d lần, chuỗi đăng lại %d lần; người bán hủy %d phiên trong 30 ngày gần nhất.",
                    prodCancelled, relistDepth, sellerCancelled30d
            );
            signals.add(new AnomalySignal(
                    AnomalyType.FREQUENT_CANCEL_OR_RELIST, sev, "Hủy hoặc đăng lại nhiều lần", detail
            ));
        }
    }

    private int countRelistDepth(Auction auction, Map<Long, Auction> auctionsById) {
        int depth = 0;
        Set<Long> visited = new HashSet<>();
        visited.add(auction.getId());
        Long parentId = auction.getRelistedFromAuctionId();
        while (parentId != null && visited.add(parentId) && depth < 10) {
            depth++;
            Auction parent = auctionsById.get(parentId);
            parentId = parent != null ? parent.getRelistedFromAuctionId() : null;
        }
        return depth;
    }

    private int computeScore(List<AnomalySignal> signals) {
        int score = 0;
        for (AnomalySignal s : signals) {
            score += switch (s.severity()) {
                case HIGH -> 40;
                case MEDIUM -> 20;
                case LOW -> 10;
            };
        }
        return score;
    }

    private Map<Long, Long> toCountMap(List<Object[]> rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> map = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            if (row[0] != null && row[1] != null) {
                map.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }
        return map;
    }
}
