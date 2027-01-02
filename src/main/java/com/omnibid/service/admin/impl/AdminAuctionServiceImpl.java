package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.admin.AdminAuctionDetailResponse;
import com.omnibid.dto.admin.AdminAuctionItemResponse;
import com.omnibid.dto.admin.AdminCancelAuctionRequest;
import com.omnibid.dto.product.ProductImageResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.WebSocketPublisher;
import com.omnibid.service.admin.AdminAuctionService;
import com.omnibid.service.admin.AdminAuditService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AdminAuctionServiceImpl implements AdminAuctionService {

    private static final Set<String> AUCTION_SORT_FIELDS = Set.of("createdAt", "id", "startTime", "endTime", "currentPrice");

    private final AuctionRepository auctionRepository;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;
    private final WebSocketPublisher webSocketPublisher;
    private final AdminAuditService adminAuditService;
    private final Clock clock;

    @Autowired
    public AdminAuctionServiceImpl(
            AuctionRepository auctionRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            CategoryRepository categoryRepository,
            UserRepository userRepository,
            OrderRepository orderRepository,
            NotificationService notificationService,
            WebSocketPublisher webSocketPublisher,
            AdminAuditService adminAuditService,
            Clock clock
    ) {
        this.auctionRepository = auctionRepository;
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.orderRepository = orderRepository;
        this.notificationService = notificationService;
        this.webSocketPublisher = webSocketPublisher;
        this.adminAuditService = adminAuditService;
        this.clock = clock;
    }

    public AdminAuctionServiceImpl(
            AuctionRepository auctionRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            CategoryRepository categoryRepository,
            UserRepository userRepository,
            OrderRepository orderRepository,
            NotificationService notificationService,
            WebSocketPublisher webSocketPublisher,
            Clock clock
    ) {
        this(auctionRepository, productRepository, productImageRepository, categoryRepository,
                userRepository, orderRepository, notificationService, webSocketPublisher, null, clock);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminAuctionItemResponse> getAuctions(CurrentUser admin, String keyword, AuctionStatus status, Long sellerId, Pageable pageable) {
        AdminServiceSupport.requireAdmin(admin);
        SortWhitelist.validate(pageable, AUCTION_SORT_FIELDS);

        Page<Auction> page = auctionRepository.findAdminAuctions(AdminServiceSupport.normalizeKeyword(keyword), status, sellerId, pageable);
        List<Auction> auctions = page.getContent();
        if (auctions.isEmpty()) {
            return PageResponse.from(page, a -> null);
        }

        Set<Long> productIds = auctions.stream().map(Auction::getProductId).collect(Collectors.toSet());
        Set<Long> sellerIds = auctions.stream().map(Auction::getSellerId).collect(Collectors.toSet());

        Map<Long, Product> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Set<Long> categoryIds = products.values().stream().map(Product::getCategoryId).collect(Collectors.toSet());
        Map<Long, String> categoryNames = categoryRepository.findAllById(categoryIds).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
        Map<Long, User> sellers = userRepository.findAllById(sellerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, List<ProductImage>> imagesByProduct = productImageRepository.findByProductIdInOrderByIdAsc(productIds).stream()
                .collect(Collectors.groupingBy(ProductImage::getProductId));

        return PageResponse.from(page, a -> {
            Product product = products.get(a.getProductId());
            Long catId = product != null ? product.getCategoryId() : null;
            List<ProductImage> images = imagesByProduct.getOrDefault(a.getProductId(), List.of());
            return new AdminAuctionItemResponse(
                    a.getId(),
                    a.getProductId(),
                    product != null ? product.getTitle() : null,
                    AdminServiceSupport.resolvePrimaryImageUrl(images),
                    catId,
                    catId != null ? categoryNames.get(catId) : null,
                    product != null ? product.getCustomCategoryName() : null,
                    a.getStatus(),
                    a.getStartPrice(),
                    a.getCurrentPrice(),
                    a.minNextBid(),
                    a.getBidCount() != null ? a.getBidCount() : 0,
                    a.reserveStatus(),
                    a.getStartTime(),
                    a.getEndTime(),
                    a.getCreatedAt(),
                    AdminServiceSupport.toUserRef(sellers.get(a.getSellerId()), a.getSellerId()),
                    a.getReservePrice()
            );
        });
    }

    @Override
    @Transactional(readOnly = true)
    public AdminAuctionDetailResponse getAuctionById(CurrentUser admin, Long auctionId) {
        AdminServiceSupport.requireAdmin(admin);

        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));
        return buildAdminAuctionDetail(auction);
    }

    @Override
    @Transactional
    public AdminAuctionDetailResponse cancelAuction(CurrentUser admin, Long auctionId, AdminCancelAuctionRequest request) {
        AdminServiceSupport.requireAdmin(admin);

        // Lock order: auctions -> products
        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        String reason = request.reason().trim();
        Instant now = Instant.now(clock);
        auction.cancel(reason);
        auction.setClosedAt(now);
        auctionRepository.save(auction);

        Product product = productRepository.findByIdForUpdate(auction.getProductId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy sản phẩm"));
        if (product.getStatus() == ProductStatus.IN_AUCTION || product.getStatus() == ProductStatus.RESERVED) {
            product.release();
            productRepository.save(product);
        }

        AdminServiceSupport.notifyAuctionCancelled(notificationService, auction, reason);
        AdminServiceSupport.broadcastAuctionCancelled(userRepository, webSocketPublisher, auction, now);

        if (adminAuditService != null) {
            adminAuditService.record(admin.id(), "AUCTION_CANCEL", "AUCTION", auctionId, reason);
        }
        log.info("Admin {} action=AUCTION_CANCEL target=AUCTION:{} reason={}", admin.id(), auctionId, reason);
        return buildAdminAuctionDetail(auction);
    }

    private AdminAuctionDetailResponse buildAdminAuctionDetail(Auction auction) {
        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        String categoryName = product != null
                ? categoryRepository.findById(product.getCategoryId()).map(Category::getName).orElse(null)
                : null;
        List<ProductImage> images = productImageRepository.findByProductIdOrderByIdAsc(auction.getProductId());
        List<ProductImageResponse> imageDtos = images.stream()
                .map(img -> new ProductImageResponse(img.getId(), img.getImageUrl(), Boolean.TRUE.equals(img.getIsPrimary())))
                .toList();

        User seller = userRepository.findById(auction.getSellerId()).orElse(null);
        User highestBidder = auction.getHighestBidderId() != null
                ? userRepository.findById(auction.getHighestBidderId()).orElse(null)
                : null;
        User winner = auction.getWinnerId() != null
                ? userRepository.findById(auction.getWinnerId()).orElse(null)
                : null;
        Long orderId = orderRepository.findByAuctionId(auction.getId()).map(Order::getId).orElse(null);

        return new AdminAuctionDetailResponse(
                auction.getId(),
                auction.getProductId(),
                product != null ? product.getTitle() : null,
                AdminServiceSupport.resolvePrimaryImageUrl(images),
                product != null ? product.getCategoryId() : null,
                categoryName,
                product != null ? product.getCustomCategoryName() : null,
                auction.getStatus(),
                auction.getStartPrice(),
                auction.getCurrentPrice(),
                auction.minNextBid(),
                auction.getBidCount() != null ? auction.getBidCount() : 0,
                auction.reserveStatus(),
                auction.getStartTime(),
                auction.getEndTime(),
                auction.getCreatedAt(),
                product != null ? product.getDescription() : null,
                product != null ? product.getCondition() : null,
                imageDtos,
                auction.getBidIncrement(),
                auction.getReservePrice(),
                AdminServiceSupport.toUserSummary(seller),
                AdminServiceSupport.toUserSummary(highestBidder),
                AdminServiceSupport.toUserSummary(winner),
                auction.getFinalPrice(),
                auction.getClosedAt(),
                auction.getCancelReason(),
                product != null ? product.getStatus() : null,
                orderId
        );
    }
}
