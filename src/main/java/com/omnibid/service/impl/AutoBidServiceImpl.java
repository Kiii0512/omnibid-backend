package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.MaskingUtils;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.dto.bid.AutoBidRequest;
import com.omnibid.dto.bid.AutoBidResponse;
import com.omnibid.dto.bid.BidHistoryItem;
import com.omnibid.dto.websocket.AuctionEvent;
import com.omnibid.entity.Auction;
import com.omnibid.entity.AutoBid;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionEventType;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.AutoBidStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.AutoBidRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.AutoBidService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AutoBidServiceImpl implements AutoBidService {

    private final AuctionRepository auctionRepository;
    private final AutoBidRepository autoBidRepository;
    private final BidRepository bidRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final ProxyBidResolver proxyBidResolver;
    private final NotificationService notificationService;
    private final WebSocketPublisher webSocketPublisher;
    private final Clock clock;

    @Override
    @Transactional
    public AutoBidResponse upsertAutoBid(Long auctionId, CurrentUser currentUser, AutoBidRequest request) {
        Long userId = currentUser.id();
        User caller = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "Tài khoản không tồn tại"));
        if (caller.isBanned()) {
            throw new BusinessException(ErrorCode.ACCOUNT_BANNED, caller.bannedMessage());
        }
        if (!caller.isEmailVerified()) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }

        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        if (product == null || product.getStatus() == ProductStatus.HIDDEN) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá");
        }

        Instant now = Instant.now(clock);
        if (auction.getStatus() != AuctionStatus.ACTIVE || !now.isBefore(auction.getEndTime())) {
            throw new BusinessException(ErrorCode.AUCTION_NOT_ACTIVE, "Phiên đấu giá không đang diễn ra");
        }
        if (auction.getSellerId().equals(userId)) {
            throw new BusinessException(ErrorCode.SELF_BID_NOT_ALLOWED, "Không thể tự đặt giá trên phiên của chính mình");
        }

        BigDecimal maxAmount = request.maxAmount();
        boolean alreadyLeading = Objects.equals(auction.getHighestBidderId(), userId);

        if (alreadyLeading) {
            if (maxAmount.compareTo(auction.getCurrentPrice()) < 0) {
                throw new BusinessException(
                        ErrorCode.BID_TOO_LOW,
                        "Giá trần tự động phải lớn hơn hoặc bằng giá hiện tại " + auction.getCurrentPrice(),
                        Map.of("minNextBid", auction.getCurrentPrice())
                );
            }
            AutoBid saved = saveOrUpdateAutoBid(auctionId, userId, maxAmount);
            log.info("Auto-bid updated by current leader: auctionId={}, userId={}", auctionId, userId);
            return toResponse(saved, auction, false);
        }

        BigDecimal minNext = auction.minNextBid();
        if (maxAmount.compareTo(minNext) < 0) {
            throw new BusinessException(
                    ErrorCode.BID_TOO_LOW,
                    "Giá trần tự động tối thiểu là " + minNext,
                    Map.of("minNextBid", minNext)
            );
        }

        AutoBid userAutoBid = saveOrUpdateAutoBid(auctionId, userId, maxAmount);
        Long previousLeaderId = auction.getHighestBidderId();

        ProxyBidResolver.ResolutionResult resolution =
                proxyBidResolver.resolveForAutoBid(auction, userAutoBid, previousLeaderId, now);

        auctionRepository.save(auction);

        for (Long outbidUserId : resolution.outbidUserIds()) {
            notificationService.notify(
                    outbidUserId,
                    NotificationType.OUTBID,
                    NotificationTemplates.outbidTitle(),
                    NotificationTemplates.outbidContent(auction.getId(), auction.getCurrentPrice()),
                    "AUCTION",
                    auction.getId()
            );
        }

        if (resolution.lastBid() != null) {
            Bid lastBid = resolution.lastBid();
            String maskedLeaderName = resolveMaskedName(lastBid.getBidderId());
            Instant bidCreatedAt = lastBid.getCreatedAt() != null ? lastBid.getCreatedAt() : now;
            BidHistoryItem bidItem = new BidHistoryItem(
                    lastBid.getId(),
                    lastBid.getAmount(),
                    maskedLeaderName,
                    bidCreatedAt,
                    lastBid.isAuto()
            );
            webSocketPublisher.publishAuctionEvent(
                    AuctionEvent.of(
                            AuctionEventType.BID_PLACED,
                            auction,
                            maskedLeaderName,
                            bidItem,
                            resolution.wasExtended(),
                            now
                    )
            );
        }

        log.info("Auto-bid processed: auctionId={}, userId={}, status={}, finalPrice={}, wasExtended={}",
                auctionId, userId, userAutoBid.getStatus(), auction.getCurrentPrice(), resolution.wasExtended());

        return toResponse(userAutoBid, auction, resolution.wasExtended());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AutoBidResponse> getMyAutoBid(Long auctionId, CurrentUser currentUser) {
        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        if (!currentUser.isAdmin()) {
            Product product = productRepository.findById(auction.getProductId()).orElse(null);
            if (product == null || product.getStatus() == ProductStatus.HIDDEN) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá");
            }
        }

        return autoBidRepository.findByAuctionIdAndUserId(auctionId, currentUser.id())
                .map(ab -> toResponse(ab, auction, false));
    }

    @Override
    @Transactional
    public void cancelAutoBid(Long auctionId, CurrentUser currentUser) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        autoBidRepository.findByAuctionIdAndUserId(auction.getId(), currentUser.id()).ifPresent(ab -> {
            if (ab.isActive()) {
                ab.setStatus(AutoBidStatus.CANCELLED);
                autoBidRepository.save(ab);
                log.info("Auto-bid cancelled: auctionId={}, userId={}", auctionId, currentUser.id());
            }
        });
    }

    private AutoBid saveOrUpdateAutoBid(Long auctionId, Long userId, BigDecimal maxAmount) {
        AutoBid entity = autoBidRepository.findByAuctionIdAndUserId(auctionId, userId)
                .orElseGet(() -> AutoBid.builder()
                        .auctionId(auctionId)
                        .userId(userId)
                        .build());
        entity.setMaxAmount(maxAmount);
        entity.setStatus(AutoBidStatus.ACTIVE);
        return autoBidRepository.saveAndFlush(entity);
    }

    private String resolveMaskedName(Long userId) {
        if (userId == null) {
            return "***";
        }
        return userRepository.findById(userId)
                .map(User::getFullName)
                .map(MaskingUtils::maskName)
                .orElse("***");
    }

    private AutoBidResponse toResponse(AutoBid ab, Auction auction, boolean wasExtended) {
        List<Bid> latestAuto = bidRepository.findLatestAutoBidsByAuctionAndBidder(
                ab.getAuctionId(), ab.getUserId(), PageRequest.of(0, 1)
        );
        Bid lastAutoBid = (latestAuto != null && !latestAuto.isEmpty()) ? latestAuto.get(0) : null;

        return new AutoBidResponse(
                ab.getId(),
                ab.getAuctionId(),
                ab.getMaxAmount(),
                ab.getStatus(),
                ab.isActive(),
                Objects.equals(auction.getHighestBidderId(), ab.getUserId()),
                auction.getCurrentPrice(),
                auction.minNextBid(),
                auction.getBidCount() != null ? auction.getBidCount() : 0,
                auction.getEndTime(),
                auction.getExtensionCount(),
                wasExtended,
                lastAutoBid != null ? lastAutoBid.getAmount() : null,
                lastAutoBid != null ? lastAutoBid.getCreatedAt() : null,
                ab.getCreatedAt(),
                ab.getUpdatedAt()
        );
    }
}
