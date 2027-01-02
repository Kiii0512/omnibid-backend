package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.admin.AdminCancelOrderRequest;
import com.omnibid.dto.admin.AdminOrderDetailResponse;
import com.omnibid.dto.order.OrderSummaryResponse;
import com.omnibid.dto.payment.PaymentHistoryResponse;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.PaymentRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.OrderChatWebSocketPublisher;
import com.omnibid.service.admin.AdminAuditService;
import com.omnibid.service.admin.AdminOrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AdminOrderServiceImpl implements AdminOrderService {

    private static final Set<String> ORDER_SORT_FIELDS = Set.of("createdAt", "id", "finalPrice", "paymentDeadline");

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final UserRepository userRepository;
    private final PaymentRepository paymentRepository;
    private final NotificationService notificationService;
    private final OrderChatWebSocketPublisher orderChatWebSocketPublisher;
    private final AdminAuditService adminAuditService;
    private final Clock clock;

    @Autowired
    public AdminOrderServiceImpl(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            UserRepository userRepository,
            PaymentRepository paymentRepository,
            NotificationService notificationService,
            OrderChatWebSocketPublisher orderChatWebSocketPublisher,
            AdminAuditService adminAuditService,
            Clock clock
    ) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.userRepository = userRepository;
        this.paymentRepository = paymentRepository;
        this.notificationService = notificationService;
        this.orderChatWebSocketPublisher = orderChatWebSocketPublisher;
        this.adminAuditService = adminAuditService;
        this.clock = clock;
    }

    public AdminOrderServiceImpl(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            UserRepository userRepository,
            PaymentRepository paymentRepository,
            NotificationService notificationService,
            Clock clock
    ) {
        this(orderRepository, productRepository, productImageRepository, userRepository,
                paymentRepository, notificationService, null, null, clock);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<OrderSummaryResponse> getOrders(CurrentUser admin, OrderStatus status, Long buyerId, Long sellerId, Instant fromDate, Instant toDate, Pageable pageable) {
        AdminServiceSupport.requireAdmin(admin);
        SortWhitelist.validate(pageable, ORDER_SORT_FIELDS);

        Page<Order> page = orderRepository.findAdminOrders(status, buyerId, sellerId, fromDate, toDate, pageable);
        List<Order> orders = page.getContent();
        if (orders.isEmpty()) {
            return PageResponse.from(page, o -> null);
        }

        Set<Long> productIds = orders.stream().map(Order::getProductId).collect(Collectors.toSet());
        Set<Long> userIds = new HashSet<>();
        for (Order o : orders) {
            userIds.add(o.getBuyerId());
            userIds.add(o.getSellerId());
        }

        Map<Long, Product> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, User> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, List<ProductImage>> imagesByProduct = productImageRepository.findByProductIdInOrderByIdAsc(productIds).stream()
                .collect(Collectors.groupingBy(ProductImage::getProductId));

        return PageResponse.from(page, o -> {
            Product product = products.get(o.getProductId());
            List<ProductImage> images = imagesByProduct.getOrDefault(o.getProductId(), List.of());
            return OrderSummaryResponse.builder()
                    .id(o.getId())
                    .auctionId(o.getAuctionId())
                    .productId(o.getProductId())
                    .title(product != null ? product.getTitle() : null)
                    .primaryImageUrl(AdminServiceSupport.resolvePrimaryImageUrl(images))
                    .finalPrice(o.getFinalPrice())
                    .status(o.getStatus())
                    .buyer(AdminServiceSupport.toUserRef(users.get(o.getBuyerId()), o.getBuyerId()))
                    .seller(AdminServiceSupport.toUserRef(users.get(o.getSellerId()), o.getSellerId()))
                    .paymentDeadline(o.getPaymentDeadline())
                    .confirmDeadline(o.getConfirmDeadline())
                    .createdAt(o.getCreatedAt())
                    .build();
        });
    }

    @Override
    @Transactional(readOnly = true)
    public AdminOrderDetailResponse getOrderById(CurrentUser admin, Long orderId) {
        AdminServiceSupport.requireAdmin(admin);

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn hàng"));
        return buildAdminOrderDetail(order);
    }

    @Override
    @Transactional
    public AdminOrderDetailResponse cancelOrder(CurrentUser admin, Long orderId, AdminCancelOrderRequest request) {
        AdminServiceSupport.requireAdmin(admin);

        // Lock order: orders -> products
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn hàng"));

        String reason = request.reason().trim();
        Instant now = Instant.now(clock);
        order.cancel(reason, now);
        orderRepository.save(order);

        Product product = productRepository.findByIdForUpdate(order.getProductId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy sản phẩm"));
        if (product.getStatus() == ProductStatus.IN_AUCTION || product.getStatus() == ProductStatus.RESERVED) {
            product.release();
            productRepository.save(product);
        }

        AdminServiceSupport.notifyOrderCancelledBoth(notificationService, order, reason);
        if (orderChatWebSocketPublisher != null) {
            orderChatWebSocketPublisher.publishChatClosed(order);
        }

        if (adminAuditService != null) {
            adminAuditService.record(admin.id(), "ORDER_CANCEL", "ORDER", orderId, reason);
        }
        log.info("Admin {} action=ORDER_CANCEL target=ORDER:{} reason={}", admin.id(), orderId, reason);
        return buildAdminOrderDetail(order);
    }

    private AdminOrderDetailResponse buildAdminOrderDetail(Order order) {
        Product product = productRepository.findById(order.getProductId()).orElse(null);
        List<ProductImage> images = productImageRepository.findByProductIdOrderByIdAsc(order.getProductId());
        User buyer = userRepository.findById(order.getBuyerId()).orElse(null);
        User seller = userRepository.findById(order.getSellerId()).orElse(null);
        List<PaymentHistoryResponse> payments = paymentRepository.findByOrderIdOrderByAttemptNoDesc(order.getId()).stream()
                .map(p -> PaymentHistoryResponse.builder()
                        .id(p.getId())
                        .attemptNo(p.getAttemptNo())
                        .amount(p.getAmount())
                        .method(p.getMethod())
                        .status(p.getStatus())
                        .failureReason(p.getFailureReason())
                        .createdAt(p.getCreatedAt())
                        .paidAt(p.getPaidAt())
                        .build())
                .toList();

        return new AdminOrderDetailResponse(
                order.getId(),
                order.getAuctionId(),
                order.getProductId(),
                product != null ? product.getTitle() : null,
                AdminServiceSupport.resolvePrimaryImageUrl(images),
                order.getFinalPrice(),
                order.getStatus(),
                AdminServiceSupport.toUserSummary(buyer),
                AdminServiceSupport.toUserSummary(seller),
                order.getPaymentDeadline(),
                order.getConfirmDeadline(),
                order.getCreatedAt(),
                order.getShippingAddress(),
                order.getPhoneNumber(),
                order.getTrackingCode(),
                order.getPaidAt(),
                order.getShippedAt(),
                order.getCompletedAt(),
                order.getCancelledAt(),
                order.getCancelReason(),
                product != null ? product.getStatus() : null,
                payments
        );
    }
}
