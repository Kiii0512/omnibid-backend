package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.admin.AdminAuctionDetailResponse;
import com.omnibid.dto.admin.AdminCancelAuctionRequest;
import com.omnibid.dto.websocket.AuctionEvent;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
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
import com.omnibid.service.admin.impl.AdminAuctionServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAuctionServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final Long ADMIN_ID = 9L;
    private static final Long USER_ID = 3L;
    private static final Long BIDDER_ID = 4L;
    private static final Long SELLER_ID = 1L;
    private static final Long AUCTION_ID = 12L;
    private static final Long PRODUCT_ID = 10L;

    private final CurrentUser adminUser = new CurrentUser(ADMIN_ID, true);
    private final CurrentUser regularUser = new CurrentUser(USER_ID, false);

    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private ProductImageRepository productImageRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private NotificationService notificationService;
    @Mock
    private WebSocketPublisher webSocketPublisher;

    private AdminAuctionServiceImpl adminAuctionService;

    private Product product;
    private Auction auction;

    @BeforeEach
    void setUp() {
        adminAuctionService = new AdminAuctionServiceImpl(
                auctionRepository,
                productRepository,
                productImageRepository,
                categoryRepository,
                userRepository,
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
    @DisplayName("cancelAuction: cancels active auction with bids, releases product, notifies seller & leader")
    void cancelAuction_Success() {
        when(auctionRepository.findByIdForUpdate(AUCTION_ID)).thenReturn(Optional.of(auction));
        when(productRepository.findByIdForUpdate(PRODUCT_ID)).thenReturn(Optional.of(product));
        when(productRepository.findById(PRODUCT_ID)).thenReturn(Optional.of(product));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(Category.builder().id(1L).name("Watches").build()));
        when(productImageRepository.findByProductIdOrderByIdAsc(PRODUCT_ID)).thenReturn(List.of());
        when(userRepository.findById(SELLER_ID)).thenReturn(Optional.of(User.builder().id(SELLER_ID).fullName("Seller").build()));
        when(userRepository.findById(BIDDER_ID)).thenReturn(Optional.of(User.builder().id(BIDDER_ID).fullName("Leader").build()));
        when(orderRepository.findByAuctionId(AUCTION_ID)).thenReturn(Optional.empty());

        AdminAuctionDetailResponse res = adminAuctionService.cancelAuction(adminUser, AUCTION_ID, new AdminCancelAuctionRequest("Vi pham chinh sach"));

        assertThat(res.status()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(res.cancelReason()).isEqualTo("Vi pham chinh sach");
        assertThat(product.getStatus()).isEqualTo(ProductStatus.AVAILABLE);
        verify(notificationService).notify(eq(SELLER_ID), eq(NotificationType.AUCTION_CANCELLED), anyString(), anyString(), eq("AUCTION"), eq(AUCTION_ID));
        verify(notificationService).notify(eq(BIDDER_ID), eq(NotificationType.AUCTION_CANCELLED), anyString(), anyString(), eq("AUCTION"), eq(AUCTION_ID));
        verify(webSocketPublisher).publishAuctionEvent(any(AuctionEvent.class));
    }

    @Test
    @DisplayName("Non-admin caller gets FORBIDDEN")
    void nonAdminCaller_ThrowsForbidden() {
        assertThatThrownBy(() -> adminAuctionService.getAuctions(regularUser, null, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
