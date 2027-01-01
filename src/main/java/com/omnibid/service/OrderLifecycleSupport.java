package com.omnibid.service;

import com.omnibid.common.NotificationTemplates;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.PaymentStatus;
import com.omnibid.enums.StrikeReasonCode;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.PaymentRepository;
import com.omnibid.repository.ProductRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Slf4j
@Component
public class OrderLifecycleSupport {

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final PaymentRepository paymentRepository;
    private final NotificationService notificationService;
    private final UserStrikeService userStrikeService;
    private final ShopService shopService;
    private final OrderChatWebSocketPublisher orderChatWebSocketPublisher;

    @Autowired
    public OrderLifecycleSupport(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            PaymentRepository paymentRepository,
            NotificationService notificationService,
            UserStrikeService userStrikeService,
            ShopService shopService,
            OrderChatWebSocketPublisher orderChatWebSocketPublisher
    ) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.paymentRepository = paymentRepository;
        this.notificationService = notificationService;
        this.userStrikeService = userStrikeService;
        this.shopService = shopService;
        this.orderChatWebSocketPublisher = orderChatWebSocketPublisher;
    }

    public OrderLifecycleSupport(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            PaymentRepository paymentRepository,
            NotificationService notificationService,
            UserStrikeService userStrikeService
    ) {
        this(orderRepository, productRepository, paymentRepository, notificationService, userStrikeService, null, null);
    }

    public OrderLifecycleSupport(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            PaymentRepository paymentRepository,
            NotificationService notificationService
    ) {
        this(orderRepository, productRepository, paymentRepository, notificationService, null, null, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expireOne(Long orderId, Instant now) {
        // Lock order -> product per v4 lock ordering (auctions -> orders -> products)
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            return;
        }
        if (!order.isPaymentOverdue(now)) {
            return;
        }
        if (paymentRepository.existsByOrderIdAndStatus(order.getId(), PaymentStatus.SUCCESS)) {
            log.info("Order {} already has SUCCESS payment, skipping expiration", order.getId());
            return;
        }

        Product product = order.getProductId() != null
                ? productRepository.findByIdForUpdate(order.getProductId()).orElse(null)
                : null;

        order.expire(now);
        orderRepository.save(order);

        if (product != null) {
            product.release();
            productRepository.save(product);
        }
        if (orderChatWebSocketPublisher != null) {
            orderChatWebSocketPublisher.publishChatClosed(order);
        }

        if (userStrikeService != null) {
            userStrikeService.recordAutoStrike(
                    order.getBuyerId(),
                    order.getId(),
                    order.getAuctionId(),
                    StrikeReasonCode.UNPAID_ORDER_EXPIRED,
                    "Đơn hàng #" + order.getId() + " quá hạn thanh toán"
            );
        }

        notificationService.notify(
                order.getBuyerId(),
                NotificationType.ORDER_UPDATE,
                NotificationTemplates.orderExpiredTitle(order.getId()),
                NotificationTemplates.orderExpiredContent(order.getId()),
                "ORDER",
                order.getId()
        );

        notificationService.notify(
                order.getSellerId(),
                NotificationType.ORDER_UPDATE,
                NotificationTemplates.orderExpiredTitle(order.getId()),
                NotificationTemplates.orderExpiredContent(order.getId()),
                "ORDER",
                order.getId()
        );

        log.info("Order {} EXPIRED at {}", order.getId(), now);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void autoCompleteOne(Long orderId, Instant now) {
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.SHIPPING) {
            return;
        }
        if (order.getConfirmDeadline() == null || now.isBefore(order.getConfirmDeadline())) {
            return;
        }

        Product product = order.getProductId() != null
                ? productRepository.findByIdForUpdate(order.getProductId()).orElse(null)
                : null;

        order.autoComplete(now);
        orderRepository.save(order);

        if (product != null) {
            product.markSold();
            productRepository.save(product);
        }

        if (shopService != null) {
            shopService.incrementCompletedOrders(order.getSellerId());
        }
        if (orderChatWebSocketPublisher != null) {
            orderChatWebSocketPublisher.publishChatClosed(order);
        }

        notificationService.notify(
                order.getBuyerId(),
                NotificationType.ORDER_UPDATE,
                NotificationTemplates.orderCompletedTitle(order.getId()),
                NotificationTemplates.orderCompletedContent(order.getId()),
                "ORDER",
                order.getId()
        );

        notificationService.notify(
                order.getSellerId(),
                NotificationType.ORDER_UPDATE,
                NotificationTemplates.orderCompletedTitle(order.getId()),
                NotificationTemplates.orderCompletedContent(order.getId()),
                "ORDER",
                order.getId()
        );

        log.info("Order {} auto-COMPLETED at {}", order.getId(), now);
    }
}
