package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.Auction;
import com.omnibid.entity.AutoBid;
import com.omnibid.entity.Bid;
import com.omnibid.entity.User;
import com.omnibid.enums.AutoBidStatus;
import com.omnibid.repository.AutoBidRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProxyBidResolver {

    public record ResolutionResult(
            Bid lastBid,
            boolean wasExtended,
            Set<Long> outbidUserIds
    ) {}

    private final AutoBidRepository autoBidRepository;
    private final BidRepository bidRepository;
    private final UserRepository userRepository;
    private final AppProperties appProperties;

    public ResolutionResult resolveAfterManualBid(
            Auction auction,
            Bid savedManualBid,
            Long bidderId,
            Long previousLeaderId,
            Instant now
    ) {
        // Handle caller's own existing auto-bid (never pit a user against themselves)
        autoBidRepository.findByAuctionIdAndUserId(auction.getId(), bidderId).ifPresent(myAuto -> {
            if (myAuto.isActive() && savedManualBid.getAmount().compareTo(myAuto.getMaxAmount()) >= 0) {
                myAuto.setStatus(AutoBidStatus.CANCELLED);
                autoBidRepository.save(myAuto);
            }
        });

        Set<Long> outbidUserIds = new LinkedHashSet<>();
        if (previousLeaderId != null && !previousLeaderId.equals(bidderId)) {
            outbidUserIds.add(previousLeaderId);
        }

        Bid lastBid = savedManualBid;
        AutoBid opponent = findBestEligibleOpponent(auction.getId(), bidderId);
        if (opponent != null) {
            if (opponent.getMaxAmount().compareTo(savedManualBid.getAmount()) > 0) {
                BigDecimal counterAmount = opponent.getMaxAmount()
                        .min(savedManualBid.getAmount().add(auction.getBidIncrement()));
                Bid counterBid = saveBidSafely(
                        auction.recordProxyAutoBid(opponent.getUserId(), counterAmount, now, false)
                );
                lastBid = counterBid;
                outbidUserIds.remove(opponent.getUserId());
                outbidUserIds.add(bidderId);
            } else {
                opponent.setStatus(AutoBidStatus.OUTBID);
                autoBidRepository.save(opponent);
                outbidUserIds.add(opponent.getUserId());
            }
        }

        markSurpassedOpponentsOutbid(auction, outbidUserIds);

        boolean wasExtended = applyAntiSnipeOnce(auction, now);
        outbidUserIds.remove(auction.getHighestBidderId());

        return new ResolutionResult(lastBid, wasExtended, outbidUserIds);
    }

    public ResolutionResult resolveForAutoBid(
            Auction auction,
            AutoBid userAutoBid,
            Long previousLeaderId,
            Instant now
    ) {
        Long userId = userAutoBid.getUserId();
        BigDecimal userMax = userAutoBid.getMaxAmount();

        Set<Long> outbidUserIds = new LinkedHashSet<>();
        if (previousLeaderId != null && !previousLeaderId.equals(userId)) {
            outbidUserIds.add(previousLeaderId);
        }

        Bid lastBid = null;
        AutoBid opponent = findBestEligibleOpponent(auction.getId(), userId);

        if (opponent == null) {
            BigDecimal target = auction.minNextBid();
            lastBid = saveBidSafely(auction.recordProxyAutoBid(userId, target, now, false));
        } else {
            BigDecimal oppMax = opponent.getMaxAmount();
            int cmp = userMax.compareTo(oppMax);
            if (cmp > 0) {
                if (isEmptyOrBelow(auction, oppMax)) {
                    saveBidSafely(auction.recordProxyAutoBid(opponent.getUserId(), oppMax, now, true));
                }
                opponent.setStatus(AutoBidStatus.OUTBID);
                autoBidRepository.save(opponent);

                BigDecimal winAmount = userMax.min(oppMax.add(auction.getBidIncrement()));
                if (auction.getBidCount() == 0 && winAmount.compareTo(auction.getStartPrice()) < 0) {
                    winAmount = auction.getStartPrice();
                }
                lastBid = saveBidSafely(auction.recordProxyAutoBid(userId, winAmount, now, false));
                outbidUserIds.add(opponent.getUserId());
            } else if (cmp < 0) {
                if (isEmptyOrBelow(auction, userMax)) {
                    saveBidSafely(auction.recordProxyAutoBid(userId, userMax, now, false));
                }
                userAutoBid.setStatus(AutoBidStatus.OUTBID);
                autoBidRepository.save(userAutoBid);

                BigDecimal counterAmount = oppMax.min(userMax.add(auction.getBidIncrement()));
                lastBid = saveBidSafely(auction.recordProxyAutoBid(opponent.getUserId(), counterAmount, now, true));
                outbidUserIds.remove(opponent.getUserId());
                outbidUserIds.add(userId);
            } else {
                // Exact tie: earlier opponent wins (created_at ASC, id ASC)
                userAutoBid.setStatus(AutoBidStatus.OUTBID);
                autoBidRepository.save(userAutoBid);

                if (isEmptyOrBelow(auction, oppMax)) {
                    lastBid = saveBidSafely(auction.recordProxyAutoBid(opponent.getUserId(), oppMax, now, true));
                }
                outbidUserIds.remove(opponent.getUserId());
                outbidUserIds.add(userId);
            }
        }

        markSurpassedOpponentsOutbid(auction, outbidUserIds);

        boolean wasExtended = lastBid != null && applyAntiSnipeOnce(auction, now);
        outbidUserIds.remove(auction.getHighestBidderId());

        return new ResolutionResult(lastBid, wasExtended, outbidUserIds);
    }

    public boolean applyAntiSnipeOnce(Auction auction, Instant now) {
        AppProperties.Auction cfg = appProperties.getAuction();
        return auction.tryApplyAntiSnipe(
                now,
                cfg.getAntiSnipeWindowSeconds(),
                cfg.getAntiSnipeExtendSeconds(),
                cfg.getAntiSnipeMaxExtensions()
        );
    }

    private AutoBid findBestEligibleOpponent(Long auctionId, Long excludeUserId) {
        List<AutoBid> candidates = autoBidRepository.findActiveOpponentsOrdered(auctionId, excludeUserId);
        for (AutoBid candidate : candidates) {
            User user = userRepository.findById(candidate.getUserId()).orElse(null);
            if (user == null || user.isBanned()) {
                candidate.setStatus(AutoBidStatus.CANCELLED);
                autoBidRepository.save(candidate);
                continue;
            }
            return candidate;
        }
        return null;
    }

    private void markSurpassedOpponentsOutbid(Auction auction, Set<Long> outbidUserIds) {
        Long leaderId = auction.getHighestBidderId();
        if (leaderId == null || auction.getCurrentPrice() == null) {
            return;
        }
        List<AutoBid> remaining = autoBidRepository.findActiveOpponentsOrdered(auction.getId(), leaderId);
        for (AutoBid ab : remaining) {
            if (ab.getMaxAmount().compareTo(auction.getCurrentPrice()) <= 0) {
                ab.setStatus(AutoBidStatus.OUTBID);
                autoBidRepository.save(ab);
                if (!Objects.equals(ab.getUserId(), leaderId)) {
                    outbidUserIds.add(ab.getUserId());
                }
            }
        }
    }

    private boolean isEmptyOrBelow(Auction auction, BigDecimal target) {
        int count = auction.getBidCount() == null ? 0 : auction.getBidCount();
        return count == 0 || target.compareTo(auction.getCurrentPrice()) > 0;
    }

    private Bid saveBidSafely(Bid bid) {
        try {
            Bid saved = bidRepository.save(bid);
            bidRepository.flush();
            return saved;
        } catch (DataIntegrityViolationException ex) {
            log.warn("Duplicate bid constraint triggered during proxy bid: auctionId={}, amount={}",
                    bid.getAuctionId(), bid.getAmount());
            throw new BusinessException(ErrorCode.CONFLICT, "Mức giá đã có người đặt, vui lòng thử lại");
        }
    }
}
