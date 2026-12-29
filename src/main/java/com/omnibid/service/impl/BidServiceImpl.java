package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.MaskingUtils;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.bid.BidHistoryItem;
import com.omnibid.dto.bid.BidRequest;
import com.omnibid.dto.bid.MyBidItem;
import com.omnibid.dto.bid.PlaceBidResponse;
import com.omnibid.dto.websocket.AuctionEvent;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionEventType;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.BidService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.WebSocketPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class BidServiceImpl implements BidService {

    private static final Set<String> BID_SORT_FIELDS = Set.of("createdAt", "amount");

    private final AuctionRepository auctionRepository;
    private final BidRepository bidRepository;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final WebSocketPublisher webSocketPublisher;
    private final NotificationService notificationService;
    private final ProxyBidResolver proxyBidResolver;
    private final Clock clock;

    @Autowired
    public BidServiceImpl(
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            OrderRepository orderRepository,
            UserRepository userRepository,
            WebSocketPublisher webSocketPublisher,
            NotificationService notificationService,
            ProxyBidResolver proxyBidResolver,
            Clock clock
    ) {
        this.auctionRepository = auctionRepository;
        this.bidRepository = bidRepository;
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.webSocketPublisher = webSocketPublisher;
        this.notificationService = notificationService;
        this.proxyBidResolver = proxyBidResolver;
        this.clock = clock;
    }

    public BidServiceImpl(
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            OrderRepository orderRepository,
            UserRepository userRepository,
            WebSocketPublisher webSocketPublisher,
            NotificationService notificationService,
            Clock clock
    ) {
        this(auctionRepository, bidRepository, productRepository, productImageRepository, orderRepository,
                userRepository, webSocketPublisher, notificationService, null, clock);
    }

    @Override
    @Transactional
    public PlaceBidResponse placeBid(Long auctionId, Long bidderId, String bidderFullName, BidRequest request) {
        // Đọc không khóa bảng users để kiểm tra xác minh email & trạng thái BANNED
        userRepository.findById(bidderId).ifPresent(user -> {
            if (user.isBanned()) {
                throw new BusinessException(ErrorCode.ACCOUNT_BANNED, user.bannedMessage());
            }
            if (!user.isEmailVerified()) {
                throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
            }
        });

        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        if (product == null || product.getStatus() == ProductStatus.HIDDEN) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá");
        }

        Long previousLeaderId = auction.getHighestBidderId();
        Instant now = Instant.now(clock);
        Bid newBid = auction.placeBid(bidderId, request.amount(), now, false);

        Bid savedBid;
        try {
            savedBid = bidRepository.save(newBid);
            bidRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            log.warn("Duplicate bid constraint triggered: auctionId={}, amount={}", auction.getId(), request.amount());
            throw new BusinessException(ErrorCode.CONFLICT, "Mức giá đã có người đặt, vui lòng thử lại");
        }

        Bid lastBid = savedBid;
        boolean wasExtended = false;
        Set<Long> outbidUserIds;

        if (proxyBidResolver != null) {
            ProxyBidResolver.ResolutionResult resolution =
                    proxyBidResolver.resolveAfterManualBid(auction, savedBid, bidderId, previousLeaderId, now);
            lastBid = resolution.lastBid();
            wasExtended = resolution.wasExtended();
            outbidUserIds = resolution.outbidUserIds();
        } else {
            outbidUserIds = (previousLeaderId != null && !previousLeaderId.equals(bidderId))
                    ? Set.of(previousLeaderId)
                    : Set.of();
        }

        auctionRepository.save(auction);

        for (Long outbidUserId : outbidUserIds) {
            notificationService.notify(
                    outbidUserId,
                    NotificationType.OUTBID,
                    NotificationTemplates.outbidTitle(),
                    NotificationTemplates.outbidContent(auction.getId(), auction.getCurrentPrice()),
                    "AUCTION",
                    auction.getId()
            );
        }

        String maskedLeaderName = lastBid.getBidderId().equals(bidderId)
                ? MaskingUtils.maskName(bidderFullName)
                : userRepository.findById(lastBid.getBidderId())
                        .map(User::getFullName)
                        .map(MaskingUtils::maskName)
                        .orElse("***");
        Instant bidCreatedAt = lastBid.getCreatedAt() != null ? lastBid.getCreatedAt() : now;
        BidHistoryItem bidItem = new BidHistoryItem(
                lastBid.getId(),
                lastBid.getAmount(),
                maskedLeaderName,
                bidCreatedAt,
                lastBid.isAuto()
        );

        webSocketPublisher.publishAuctionEvent(
                AuctionEvent.of(AuctionEventType.BID_PLACED, auction, maskedLeaderName, bidItem, wasExtended, now)
        );

        boolean callerLeading = Objects.equals(auction.getHighestBidderId(), bidderId);
        boolean wasAutoOutbid = !callerLeading
                && lastBid != null
                && lastBid.isAuto()
                && !Objects.equals(lastBid.getBidderId(), bidderId);

        log.info("Bid placed successfully: bidId={}, auctionId={}, bidderId={}, amount={}, finalPrice={}, leading={}, wasAutoOutbid={}, wasExtended={}",
                savedBid.getId(), auction.getId(), bidderId, savedBid.getAmount(),
                auction.getCurrentPrice(), callerLeading, wasAutoOutbid, wasExtended);

        return new PlaceBidResponse(
                savedBid.getId(),
                auction.getId(),
                savedBid.getAmount(),
                savedBid.getAmount(),
                auction.getCurrentPrice(),
                auction.getBidCount(),
                auction.minNextBid(),
                callerLeading,
                wasAutoOutbid,
                auction.getEndTime(),
                auction.getExtensionCount(),
                wasExtended,
                false
        );
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<BidHistoryItem> getBidsByAuction(Long auctionId, CurrentUser currentUser, Pageable pageable) {
        SortWhitelist.validate(pageable, BID_SORT_FIELDS);

        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        boolean isAdmin = currentUser != null && currentUser.isAdmin();
        if (!isAdmin) {
            Product product = productRepository.findById(auction.getProductId()).orElse(null);
            if (product == null || product.getStatus() == ProductStatus.HIDDEN) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá");
            }
        }

        Page<Bid> page = bidRepository.findByAuctionId(auctionId, pageable);
        List<Bid> bids = page.getContent();
        if (bids.isEmpty()) {
            return PageResponse.<BidHistoryItem>builder()
                    .content(List.of())
                    .page(page.getNumber())
                    .size(page.getSize())
                    .totalElements(page.getTotalElements())
                    .totalPages(page.getTotalPages())
                    .build();
        }

        Set<Long> bidderIds = bids.stream()
                .map(Bid::getBidderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> maskedNames = userRepository.findAllById(bidderIds).stream()
                .collect(Collectors.toMap(User::getId, u -> MaskingUtils.maskName(u.getFullName()), (a, b) -> a));

        List<BidHistoryItem> content = bids.stream()
                .map(bid -> new BidHistoryItem(
                        bid.getId(),
                        bid.getAmount(),
                        maskedNames.getOrDefault(bid.getBidderId(), "***"),
                        bid.getCreatedAt(),
                        bid.isAuto()
                ))
                .toList();

        return PageResponse.<BidHistoryItem>builder()
                .content(content)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MyBidItem> getMyBids(Long bidderId, Long auctionId, Pageable pageable) {
        SortWhitelist.validate(pageable, BID_SORT_FIELDS);

        Page<Bid> page = (auctionId != null)
                ? bidRepository.findByBidderIdAndAuctionId(bidderId, auctionId, pageable)
                : bidRepository.findByBidderId(bidderId, pageable);

        List<Bid> bids = page.getContent();
        if (bids.isEmpty()) {
            return PageResponse.<MyBidItem>builder()
                    .content(List.of())
                    .page(page.getNumber())
                    .size(page.getSize())
                    .totalElements(page.getTotalElements())
                    .totalPages(page.getTotalPages())
                    .build();
        }

        Set<Long> auctionIds = bids.stream()
                .map(Bid::getAuctionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Auction> auctionMap = auctionRepository.findAllById(auctionIds).stream()
                .collect(Collectors.toMap(Auction::getId, a -> a, (a, b) -> a));

        Set<Long> productIds = auctionMap.values().stream()
                .map(Auction::getProductId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Product> productMap = productIds.isEmpty()
                ? Map.of()
                : productRepository.findAllById(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a));

        Map<Long, String> primaryImageUrls = new HashMap<>();
        if (!productIds.isEmpty()) {
            Map<Long, List<ProductImage>> grouped = productImageRepository
                    .findByProductIdInOrderByIdAsc(productIds).stream()
                    .collect(Collectors.groupingBy(ProductImage::getProductId));
            grouped.forEach((pid, imgs) -> {
                String url = imgs.stream()
                        .filter(img -> Boolean.TRUE.equals(img.getIsPrimary()))
                        .map(ProductImage::getImageUrl)
                        .findFirst()
                        .orElse(imgs.isEmpty() ? null : imgs.get(0).getImageUrl());
                primaryImageUrls.put(pid, url);
            });
        }

        List<Long> wonAuctionIds = auctionMap.values().stream()
                .filter(a -> a.getStatus() == AuctionStatus.ENDED && Objects.equals(a.getWinnerId(), bidderId))
                .map(Auction::getId)
                .toList();
        Map<Long, Long> orderIdByAuction = wonAuctionIds.isEmpty()
                ? Map.of()
                : orderRepository.findByAuctionIdIn(wonAuctionIds).stream()
                        .collect(Collectors.toMap(Order::getAuctionId, Order::getId, (a, b) -> a));

        List<MyBidItem> content = bids.stream().map(bid -> {
            Auction auction = auctionMap.get(bid.getAuctionId());
            Product product = auction != null ? productMap.get(auction.getProductId()) : null;
            String primaryImageUrl = product != null ? primaryImageUrls.get(product.getId()) : null;
            boolean leading = auction != null && Objects.equals(auction.getHighestBidderId(), bidderId);
            Long orderId = (auction != null
                    && auction.getStatus() == AuctionStatus.ENDED
                    && Objects.equals(auction.getWinnerId(), bidderId))
                    ? orderIdByAuction.get(auction.getId())
                    : null;

            return new MyBidItem(
                    bid.getId(),
                    bid.getAuctionId(),
                    product != null ? product.getTitle() : null,
                    primaryImageUrl,
                    bid.getAmount(),
                    bid.getCreatedAt(),
                    auction != null ? auction.getStatus() : null,
                    auction != null ? auction.getCurrentPrice() : null,
                    auction != null ? auction.getEndTime() : null,
                    leading,
                    orderId,
                    bid.isAuto()
            );
        }).toList();

        return PageResponse.<MyBidItem>builder()
                .content(content)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .build();
    }
}
