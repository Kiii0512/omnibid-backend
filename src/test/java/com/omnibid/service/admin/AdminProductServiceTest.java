package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.admin.AdminProductItemResponse;
import com.omnibid.dto.admin.ProductHideResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductCondition;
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
import com.omnibid.service.admin.impl.AdminProductServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminProductServiceTest {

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
    private ProductRepository productRepository;
    @Mock
    private ProductImageRepository productImageRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private NotificationService notificationService;
    @Mock
    private WebSocketPublisher webSocketPublisher;

    private AdminProductServiceImpl adminProductService;

    private Product product;
    private Auction auction;

    @BeforeEach
    void setUp() {
        adminProductService = new AdminProductServiceImpl(
                productRepository,
                productImageRepository,
                categoryRepository,
                userRepository,
                auctionRepository,
                orderRepository,
                notificationService,
                webSocketPublisher,
                clock
        );

        product = Product.builder()
                .id(PRODUCT_ID)
                .sellerId(SELLER_ID)
                .categoryId(1L)
                .title("Dong ho co")
                .description("Mo ta")
                .condition(ProductCondition.GOOD)
                .status(ProductStatus.IN_AUCTION)
                .build();

        auction = Auction.builder()
                .id(AUCTION_ID)
                .productId(PRODUCT_ID)
                .sellerId(SELLER_ID)
                .status(AuctionStatus.ACTIVE)
                .startPrice(BigDecimal.valueOf(500000))
                .bidIncrement(BigDecimal.valueOf(10000))
                .currentPrice(BigDecimal.valueOf(540000))
                .highestBidderId(BIDDER_ID)
                .bidCount(3)
                .startTime(NOW.minusSeconds(3600))
                .endTime(NOW.plusSeconds(3600))
                .build();
    }

    @Test
    @DisplayName("getProducts: returns AdminProductItemResponse with seller, images, activeAuctionId, everAuctioned")
    void getProducts_MapsDerivedFields() {
        when(productRepository.findAdminProducts(eq("dong ho"), eq(1L), eq(ProductStatus.IN_AUCTION), any()))
                .thenReturn(new PageImpl<>(List.of(product)));
        when(categoryRepository.findAllById(Set.of(1L)))
                .thenReturn(List.of(Category.builder().id(1L).name("Watches").build()));
        when(userRepository.findAllById(Set.of(SELLER_ID)))
                .thenReturn(List.of(User.builder().id(SELLER_ID).fullName("Seller A").build()));
        when(productImageRepository.findByProductIdInOrderByIdAsc(List.of(PRODUCT_ID)))
                .thenReturn(List.of(ProductImage.builder().id(1L).productId(PRODUCT_ID).imageUrl("https://img/1.jpg").isPrimary(true).build()));
        when(auctionRepository.findByProductIdInAndStatusIn(eq(List.of(PRODUCT_ID)), anyList()))
                .thenReturn(List.of(auction));
        when(auctionRepository.findProductIdsWithAnyAuction(List.of(PRODUCT_ID)))
                .thenReturn(Set.of(PRODUCT_ID));

        var res = adminProductService.getProducts(adminUser, "  dong ho  ", 1L, ProductStatus.IN_AUCTION, PageRequest.of(0, 10));
        assertThat(res.getContent()).hasSize(1);
        AdminProductItemResponse item = res.getContent().get(0);
        assertThat(item.primaryImageUrl()).isEqualTo("https://img/1.jpg");
        assertThat(item.imageCount()).isEqualTo(1);
        assertThat(item.activeAuctionId()).isEqualTo(AUCTION_ID);
        assertThat(item.everAuctioned()).isTrue();
        assertThat(item.seller().fullName()).isEqualTo("Seller A");
    }

    @Test
    @DisplayName("hideProduct: locks auctions -> orders -> product, cancels open auctions & pending orders, hides product")
    void hideProduct_Success() {
        Order pendingOrder = Order.builder()
                .id(ORDER_ID)
                .productId(PRODUCT_ID)
                .buyerId(BIDDER_ID)
                .sellerId(SELLER_ID)
                .status(OrderStatus.PENDING_PAYMENT)
                .build();

        when(auctionRepository.findIdsByProductIdAndStatusInOrderByIdAsc(eq(PRODUCT_ID), anyList()))
                .thenReturn(List.of(AUCTION_ID));
        when(orderRepository.findIdsByProductIdAndStatusInOrderByIdAsc(eq(PRODUCT_ID), anyList()))
                .thenReturn(List.of(ORDER_ID));
        when(auctionRepository.findAllByIdInForUpdateOrderByIdAsc(List.of(AUCTION_ID)))
                .thenReturn(List.of(auction));
        when(orderRepository.findAllByIdInForUpdateOrderByIdAsc(List.of(ORDER_ID)))
                .thenReturn(List.of(pendingOrder));
        when(productRepository.findByIdForUpdate(PRODUCT_ID)).thenReturn(Optional.of(product));
        when(userRepository.findById(BIDDER_ID)).thenReturn(Optional.of(User.builder().id(BIDDER_ID).fullName("Le Minh").build()));

        ProductHideResponse res = adminProductService.hideProduct(adminUser, PRODUCT_ID, "Vi pham");

        assertThat(res.id()).isEqualTo(PRODUCT_ID);
        assertThat(res.status()).isEqualTo(ProductStatus.HIDDEN);
        assertThat(res.cancelledAuctions()).isEqualTo(1);
        assertThat(res.cancelledOrders()).isEqualTo(1);
        assertThat(product.getStatus()).isEqualTo(ProductStatus.HIDDEN);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(pendingOrder.getStatus()).isEqualTo(OrderStatus.CANCELLED);

        InOrder inOrder = inOrder(auctionRepository, orderRepository, productRepository);
        inOrder.verify(auctionRepository).findAllByIdInForUpdateOrderByIdAsc(List.of(AUCTION_ID));
        inOrder.verify(orderRepository).findAllByIdInForUpdateOrderByIdAsc(List.of(ORDER_ID));
        inOrder.verify(productRepository).findByIdForUpdate(PRODUCT_ID);

        verify(notificationService).notify(eq(BIDDER_ID), eq(NotificationType.ORDER_UPDATE), anyString(), anyString(), eq("ORDER"), eq(ORDER_ID));
        verify(notificationService).notify(eq(SELLER_ID), eq(NotificationType.ORDER_UPDATE), anyString(), anyString(), eq("ORDER"), eq(ORDER_ID));
    }

    @ParameterizedTest
    @EnumSource(value = ProductStatus.class, names = {"HIDDEN", "SOLD"})
    @DisplayName("hideProduct: already HIDDEN or SOLD throws INVALID_STATUS_TRANSITION")
    void hideProduct_InvalidStatus(ProductStatus invalidStatus) {
        product.setStatus(invalidStatus);
        when(auctionRepository.findIdsByProductIdAndStatusInOrderByIdAsc(eq(PRODUCT_ID), anyList())).thenReturn(List.of());
        when(orderRepository.findIdsByProductIdAndStatusInOrderByIdAsc(eq(PRODUCT_ID), anyList())).thenReturn(List.of());
        when(productRepository.findByIdForUpdate(PRODUCT_ID)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> adminProductService.hideProduct(adminUser, PRODUCT_ID, "reason"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.INVALID_STATUS_TRANSITION);
    }

    @Test
    @DisplayName("hideProduct: throws CONFLICT when concurrent open auction or pending order appears after locking product (HIGH-01)")
    void hideProduct_ConcurrentOpenAuctionOrPendingOrder_ThrowsConflict() {
        when(auctionRepository.findIdsByProductIdAndStatusInOrderByIdAsc(eq(PRODUCT_ID), anyList())).thenReturn(List.of());
        when(orderRepository.findIdsByProductIdAndStatusInOrderByIdAsc(eq(PRODUCT_ID), anyList())).thenReturn(List.of());
        when(productRepository.findByIdForUpdate(PRODUCT_ID)).thenReturn(Optional.of(product));
        when(auctionRepository.existsByProductIdAndStatusIn(eq(PRODUCT_ID), anyList())).thenReturn(true);

        assertThatThrownBy(() -> adminProductService.hideProduct(adminUser, PRODUCT_ID, "Vi pham"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CONFLICT);
        assertThat(product.getStatus()).isNotEqualTo(ProductStatus.HIDDEN);
        verify(productRepository, never()).save(any());
    }

    @Test
    @DisplayName("Non-admin caller gets FORBIDDEN")
    void nonAdminCaller_ThrowsForbidden() {
        assertThatThrownBy(() -> adminProductService.getProducts(regularUser, null, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
