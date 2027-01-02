package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.admin.AdminProductDetailResponse;
import com.omnibid.dto.admin.AdminProductItemResponse;
import com.omnibid.dto.admin.ProductHideResponse;
import com.omnibid.dto.product.ProductImageResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.OrderChatWebSocketPublisher;
import com.omnibid.service.WebSocketPublisher;
import com.omnibid.service.admin.AdminAuditService;
import com.omnibid.service.admin.AdminProductService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AdminProductServiceImpl implements AdminProductService {

    private static final Set<String> PRODUCT_SORT_FIELDS = Set.of("createdAt", "id", "title");

    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;
    private final WebSocketPublisher webSocketPublisher;
    private final OrderChatWebSocketPublisher orderChatWebSocketPublisher;
    private final AdminAuditService adminAuditService;
    private final Clock clock;

    @Autowired
    public AdminProductServiceImpl(
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            CategoryRepository categoryRepository,
            UserRepository userRepository,
            AuctionRepository auctionRepository,
            OrderRepository orderRepository,
            NotificationService notificationService,
            WebSocketPublisher webSocketPublisher,
            OrderChatWebSocketPublisher orderChatWebSocketPublisher,
            AdminAuditService adminAuditService,
            Clock clock
    ) {
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.auctionRepository = auctionRepository;
        this.orderRepository = orderRepository;
        this.notificationService = notificationService;
        this.webSocketPublisher = webSocketPublisher;
        this.orderChatWebSocketPublisher = orderChatWebSocketPublisher;
        this.adminAuditService = adminAuditService;
        this.clock = clock;
    }

    public AdminProductServiceImpl(
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            CategoryRepository categoryRepository,
            UserRepository userRepository,
            AuctionRepository auctionRepository,
            OrderRepository orderRepository,
            NotificationService notificationService,
            WebSocketPublisher webSocketPublisher,
            Clock clock
    ) {
        this(productRepository, productImageRepository, categoryRepository, userRepository,
                auctionRepository, orderRepository, notificationService, webSocketPublisher, null, null, clock);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminProductItemResponse> getProducts(CurrentUser admin, String keyword, Long categoryId, ProductStatus status, Pageable pageable) {
        AdminServiceSupport.requireAdmin(admin);
        SortWhitelist.validate(pageable, PRODUCT_SORT_FIELDS);

        Page<Product> page = productRepository.findAdminProducts(AdminServiceSupport.normalizeKeyword(keyword), categoryId, status, pageable);
        List<Product> products = page.getContent();
        if (products.isEmpty()) {
            return PageResponse.from(page, p -> null);
        }

        List<Long> productIds = products.stream().map(Product::getId).toList();
        Set<Long> categoryIds = products.stream().map(Product::getCategoryId).collect(Collectors.toSet());
        Set<Long> sellerIds = products.stream().map(Product::getSellerId).collect(Collectors.toSet());

        Map<Long, String> categoryNames = categoryRepository.findAllById(categoryIds).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
        Map<Long, User> sellers = userRepository.findAllById(sellerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, List<ProductImage>> imagesByProduct = productImageRepository.findByProductIdInOrderByIdAsc(productIds).stream()
                .collect(Collectors.groupingBy(ProductImage::getProductId));
        Map<Long, Long> activeAuctionByProduct = auctionRepository.findByProductIdInAndStatusIn(
                        productIds, AdminServiceSupport.OPEN_AUCTION_STATUSES).stream()
                .collect(Collectors.toMap(Auction::getProductId, Auction::getId, (a, b) -> a));
        Set<Long> everAuctionedIds = auctionRepository.findProductIdsWithAnyAuction(productIds);

        return PageResponse.from(page, p -> {
            List<ProductImage> images = imagesByProduct.getOrDefault(p.getId(), List.of());
            User seller = sellers.get(p.getSellerId());
            return new AdminProductItemResponse(
                    p.getId(),
                    p.getTitle(),
                    p.getCategoryId(),
                    categoryNames.get(p.getCategoryId()),
                    p.getCustomCategoryName(),
                    p.getCondition(),
                    p.getStatus(),
                    AdminServiceSupport.resolvePrimaryImageUrl(images),
                    images.size(),
                    activeAuctionByProduct.get(p.getId()),
                    everAuctionedIds.contains(p.getId()),
                    p.getCreatedAt(),
                    AdminServiceSupport.toUserRef(seller, p.getSellerId())
            );
        });
    }

    @Override
    @Transactional(readOnly = true)
    public AdminProductDetailResponse getProductById(CurrentUser admin, Long productId) {
        AdminServiceSupport.requireAdmin(admin);

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy sản phẩm"));
        String categoryName = categoryRepository.findById(product.getCategoryId())
                .map(Category::getName)
                .orElse(null);
        User seller = userRepository.findById(product.getSellerId()).orElse(null);
        List<ProductImage> images = productImageRepository.findByProductIdOrderByIdAsc(productId);
        Long activeAuctionId = auctionRepository.findFirstByProductIdAndStatusIn(
                        productId, AdminServiceSupport.OPEN_AUCTION_STATUSES)
                .map(Auction::getId)
                .orElse(null);
        boolean everAuctioned = auctionRepository.existsByProductId(productId);

        List<ProductImageResponse> imageDtos = images.stream()
                .map(img -> new ProductImageResponse(img.getId(), img.getImageUrl(), Boolean.TRUE.equals(img.getIsPrimary())))
                .toList();

        return new AdminProductDetailResponse(
                product.getId(),
                product.getTitle(),
                product.getDescription(),
                product.getCategoryId(),
                categoryName,
                product.getCustomCategoryName(),
                product.getCondition(),
                product.getStatus(),
                AdminServiceSupport.resolvePrimaryImageUrl(images),
                images.size(),
                activeAuctionId,
                everAuctioned,
                imageDtos,
                product.getCreatedAt(),
                product.getUpdatedAt(),
                AdminServiceSupport.toUserSummary(seller)
        );
    }

    @Override
    @Transactional
    public ProductHideResponse hideProduct(CurrentUser admin, Long productId, String reason) {
        AdminServiceSupport.requireAdmin(admin);

        // Lock order: auctions -> orders -> products (BUSINESS_RULES §5.8)
        Instant now = Instant.now(clock);
        String hideReason = "Sản phẩm bị ẩn";

        // Round 1: Lock and cancel open auctions first
        List<Long> openAuctionIds = auctionRepository.findIdsByProductIdAndStatusInOrderByIdAsc(
                productId, AdminServiceSupport.OPEN_AUCTION_STATUSES);
        List<Auction> cancelledAuctions = new ArrayList<>();
        if (!openAuctionIds.isEmpty()) {
            for (Auction auc : auctionRepository.findAllByIdInForUpdateOrderByIdAsc(openAuctionIds)) {
                if (auc.isOpen()) {
                    auc.cancel(hideReason);
                    auc.setClosedAt(now);
                    auctionRepository.save(auc);
                    cancelledAuctions.add(auc);
                }
            }
            auctionRepository.flush();
        }

        // Round 2: Query pending orders AFTER open auctions are locked/cancelled (prevents missing newly closed auction orders)
        List<Long> pendingOrderIds = orderRepository.findIdsByProductIdAndStatusInOrderByIdAsc(
                productId, List.of(OrderStatus.PENDING_PAYMENT));
        List<Order> cancelledOrders = new ArrayList<>();
        if (!pendingOrderIds.isEmpty()) {
            for (Order ord : orderRepository.findAllByIdInForUpdateOrderByIdAsc(pendingOrderIds)) {
                if (ord.getStatus() == OrderStatus.PENDING_PAYMENT) {
                    ord.cancel(hideReason, now);
                    orderRepository.save(ord);
                    cancelledOrders.add(ord);
                }
            }
            orderRepository.flush();
        }

        // Round 3: Lock product and verify no concurrent auction/order was created before locking product (TOCTOU guard)
        Product product = productRepository.findByIdForUpdate(productId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy sản phẩm"));

        boolean hasConcurrentOpenAuction = auctionRepository.existsByProductIdAndStatusIn(
                productId, AdminServiceSupport.OPEN_AUCTION_STATUSES);
        boolean hasConcurrentPendingOrder = orderRepository.existsByProductIdAndStatusIn(
                productId, List.of(OrderStatus.PENDING_PAYMENT));
        if (hasConcurrentOpenAuction || hasConcurrentPendingOrder) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "Trạng thái phiên đấu giá hoặc đơn hàng vừa thay đổi đồng thời, vui lòng thử lại"
            );
        }

        product.hide();
        productRepository.save(product);

        // Notifications & WebSocket (emitted AFTER_COMMIT; rolled back if product.hide() threw)
        for (Auction auc : cancelledAuctions) {
            AdminServiceSupport.notifyAuctionCancelled(notificationService, auc, hideReason);
            AdminServiceSupport.broadcastAuctionCancelled(userRepository, webSocketPublisher, auc, now);
        }
        for (Order ord : cancelledOrders) {
            AdminServiceSupport.notifyOrderCancelledBoth(notificationService, ord, hideReason);
            if (orderChatWebSocketPublisher != null) {
                orderChatWebSocketPublisher.publishChatClosed(ord);
            }
        }

        if (adminAuditService != null) {
            adminAuditService.record(admin.id(), "PRODUCT_HIDE", "PRODUCT", productId, reason);
        }
        log.info("Admin {} action=PRODUCT_HIDE target=PRODUCT:{} reason={} cancelledAuctions={} cancelledOrders={}",
                admin.id(), productId, reason, cancelledAuctions.size(), cancelledOrders.size());

        return new ProductHideResponse(productId, ProductStatus.HIDDEN, cancelledAuctions.size(), cancelledOrders.size());
    }
}
