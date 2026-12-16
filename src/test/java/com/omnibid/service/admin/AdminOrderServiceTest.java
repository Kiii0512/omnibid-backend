package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.admin.AdminCancelOrderRequest;
import com.omnibid.dto.admin.AdminOrderDetailResponse;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductCondition;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.PaymentRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.admin.impl.AdminOrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminOrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final Long ADMIN_ID = 9L;
    private static final Long USER_ID = 3L;
    private static final Long BIDDER_ID = 4L;
    private static final Long SELLER_ID = 1L;
    private static final Long AUCTION_ID = 12L;
    private static final Long ORDER_ID = 20L;
    private static final Long PRODUCT_ID = 10L;

    private final CurrentUser adminUser = new CurrentUser(ADMIN_ID, true);
    private final CurrentUser regularUser = new CurrentUser(USER_ID, false);

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private ProductImageRepository productImageRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private NotificationService notificationService;

    private AdminOrderServiceImpl adminOrderService;

    private Product product;

    @BeforeEach
    void setUp() {
        adminOrderService = new AdminOrderServiceImpl(
                orderRepository,
                productRepository,
                productImageRepository,
                userRepository,
                paymentRepository,
                notificationService,
                clock
        );

        product = Product.builder()
                .id(PRODUCT_ID)
                .sellerId(SELLER_ID)
                .categoryId(1L)
                .title("Dong ho co")
                .description("Mo ta")
                .condition(ProductCondition.GOOD)
                .status(ProductStatus.RESERVED)
                .build();
    }

    @Test
    @DisplayName("cancelOrder: cancels PENDING_PAYMENT, releases product, notifies both parties")
    void cancelOrder_PendingPayment_Success() {
        Order order = Order.builder()
                .id(ORDER_ID)
                .auctionId(AUCTION_ID)
                .productId(PRODUCT_ID)
                .buyerId(BIDDER_ID)
                .sellerId(SELLER_ID)
                .finalPrice(BigDecimal.valueOf(540000))
                .status(OrderStatus.PENDING_PAYMENT)
                .build();

        when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));
        when(productRepository.findByIdForUpdate(PRODUCT_ID)).thenReturn(Optional.of(product));
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product));
        when(productImageRepository.findByProductIdOrderByIdAsc(PRODUCT_ID)).thenReturn(List.of());
        when(userRepository.findById(BIDDER_ID)).thenReturn(Optional.of(User.builder().id(BIDDER_ID).fullName("Buyer").build()));
        when(userRepository.findById(SELLER_ID)).thenReturn(Optional.of(User.builder().id(SELLER_ID).fullName("Seller").build()));
        when(paymentRepository.findByOrderIdOrderByAttemptNoDesc(ORDER_ID)).thenReturn(List.of());

        AdminOrderDetailResponse res = adminOrderService.cancelOrder(adminUser, ORDER_ID, new AdminCancelOrderRequest("Huy don"));

        assertThat(res.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(res.cancelReason()).isEqualTo("Huy don");
        assertThat(product.getStatus()).isEqualTo(ProductStatus.AVAILABLE);
        verify(notificationService).notify(eq(BIDDER_ID), eq(NotificationType.ORDER_UPDATE), anyString(), anyString(), eq("ORDER"), eq(ORDER_ID));
        verify(notificationService).notify(eq(SELLER_ID), eq(NotificationType.ORDER_UPDATE), anyString(), anyString(), eq("ORDER"), eq(ORDER_ID));
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"PAID", "SHIPPING", "COMPLETED", "CANCELLED", "EXPIRED"})
    @DisplayName("cancelOrder: non-PENDING_PAYMENT throws INVALID_STATUS_TRANSITION (BR-14)")
    void cancelOrder_NonPendingPayment_Throws(OrderStatus status) {
        Order order = Order.builder().id(ORDER_ID).productId(PRODUCT_ID).status(status).build();
        when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> adminOrderService.cancelOrder(adminUser, ORDER_ID, new AdminCancelOrderRequest("Huy don")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.INVALID_STATUS_TRANSITION);
    }

    @Test
    @DisplayName("Non-admin caller gets FORBIDDEN")
    void nonAdminCaller_ThrowsForbidden() {
        assertThatThrownBy(() -> adminOrderService.getOrders(regularUser, null, null, null, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
