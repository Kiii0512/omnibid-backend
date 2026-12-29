package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.admin.AdminBanUserResponse;
import com.omnibid.dto.admin.AdminUnbanUserResponse;
import com.omnibid.dto.websocket.AuctionEvent;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductCondition;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.RefreshTokenService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.WebSocketPublisher;
import com.omnibid.service.admin.impl.AdminUserServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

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
    private UserRepository userRepository;
    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private NotificationService notificationService;
    @Mock
    private WebSocketPublisher webSocketPublisher;
    @Mock
    private RefreshTokenService refreshTokenService;

    private AdminUserServiceImpl adminUserService;

    private User activeUser;
    private Product product;
    private Auction auction;

    @BeforeEach
    void setUp() {
        adminUserService = new AdminUserServiceImpl(
                userRepository,
                auctionRepository,
                orderRepository,
                productRepository,
                notificationService,
                webSocketPublisher,
                refreshTokenService,
                clock
        );

        activeUser = User.builder()
                .id(USER_ID)
                .fullName("Nguyen Van A")
                .email("a@example.com")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .tokenVersion(2)
                .build();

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
    @DisplayName("banUser: updates status without locking users, locks auctions -> orders -> products, notifies correctly")
    void banUser_CancelsAuctionsAndPendingOrders_InLockOrder() {
        User seller = User.builder()
                .id(SELLER_ID)
                .fullName("Seller")
                .email("seller@example.com")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .build();
        Order pendingOrder = Order.builder()
                .id(ORDER_ID)
                .auctionId(99L)
                .productId(11L)
                .sellerId(SELLER_ID)
                .buyerId(BIDDER_ID)
                .finalPrice(BigDecimal.valueOf(600000))
                .status(OrderStatus.PENDING_PAYMENT)
                .build();
        Product prodForOrder = Product.builder()
                .id(11L)
                .sellerId(SELLER_ID)
                .status(ProductStatus.RESERVED)
                .build();

        when(userRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(userRepository.findById(BIDDER_ID)).thenReturn(Optional.of(User.builder().id(BIDDER_ID).fullName("Le Minh").build()));
        when(auctionRepository.findIdsBySellerIdAndStatusInOrderByIdAsc(eq(SELLER_ID), anyList()))
                .thenReturn(List.of(AUCTION_ID));
        when(auctionRepository.findAllByIdInForUpdateOrderByIdAsc(List.of(AUCTION_ID)))
                .thenReturn(List.of(auction));
        when(orderRepository.findUnpaidOrderIdsByUserOrderByIdAsc(SELLER_ID))
                .thenReturn(List.of(ORDER_ID));
        when(orderRepository.findAllByIdInForUpdateOrderByIdAsc(List.of(ORDER_ID)))
                .thenReturn(List.of(pendingOrder));
        when(productRepository.findAllByIdInForUpdateOrderByIdAsc(List.of(PRODUCT_ID, 11L)))
                .thenReturn(List.of(product, prodForOrder));

        AdminBanUserResponse res = adminUserService.banUser(adminUser, SELLER_ID, "Vi pham");

        assertThat(res.id()).isEqualTo(SELLER_ID);
        assertThat(res.status()).isEqualTo(UserStatus.BANNED);
        assertThat(res.cancelledAuctions()).isEqualTo(1);
        assertThat(res.cancelledOrders()).isEqualTo(1);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(pendingOrder.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(product.getStatus()).isEqualTo(ProductStatus.AVAILABLE);
        assertThat(prodForOrder.getStatus()).isEqualTo(ProductStatus.AVAILABLE);

        InOrder inOrder = inOrder(userRepository, auctionRepository, orderRepository, productRepository);
        inOrder.verify(userRepository).banUserWithReason(SELLER_ID, UserStatus.BANNED, NOW, "Vi pham");
        inOrder.verify(auctionRepository).findAllByIdInForUpdateOrderByIdAsc(List.of(AUCTION_ID));
        inOrder.verify(orderRepository).findAllByIdInForUpdateOrderByIdAsc(List.of(ORDER_ID));
        inOrder.verify(productRepository).findAllByIdInForUpdateOrderByIdAsc(List.of(PRODUCT_ID, 11L));

        verify(refreshTokenService).revokeAllForUser(SELLER_ID);

        verify(notificationService).notify(eq(SELLER_ID), eq(NotificationType.AUCTION_CANCELLED), anyString(), anyString(), eq("AUCTION"), eq(AUCTION_ID));
        verify(notificationService).notify(eq(BIDDER_ID), eq(NotificationType.AUCTION_CANCELLED), anyString(), anyString(), eq("AUCTION"), eq(AUCTION_ID));
        verify(notificationService).notify(eq(BIDDER_ID), eq(NotificationType.ORDER_UPDATE), anyString(), anyString(), eq("ORDER"), eq(ORDER_ID));
        verify(notificationService, never()).notify(eq(SELLER_ID), eq(NotificationType.ORDER_UPDATE), anyString(), anyString(), eq("ORDER"), eq(ORDER_ID));
        verify(webSocketPublisher).publishAuctionEvent(any(AuctionEvent.class));
    }

    @Test
    @DisplayName("banUser: rejects ADMIN (CANNOT_BAN_ADMIN) and already BANNED (INVALID_STATUS_TRANSITION)")
    void banUser_InvalidCases() {
        User otherAdmin = User.builder().id(88L).role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
        when(userRepository.findById(88L)).thenReturn(Optional.of(otherAdmin));
        assertThatThrownBy(() -> adminUserService.banUser(adminUser, 88L, "test"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CANNOT_BAN_ADMIN);

        activeUser.setStatus(UserStatus.BANNED);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(activeUser));
        assertThatThrownBy(() -> adminUserService.banUser(adminUser, USER_ID, "test"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.INVALID_STATUS_TRANSITION);

        verify(userRepository, never()).banUserWithReason(any(), any(), any(), any());
    }

    @Test
    @DisplayName("banUser: sets BANNED + bannedAt + banReason + increments token_version and revokes refresh tokens")
    void banUser_IncrementsTokenVersionAndRevokesRefreshTokens() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(activeUser));
        when(auctionRepository.findIdsBySellerIdAndStatusInOrderByIdAsc(eq(USER_ID), anyList()))
                .thenReturn(List.of());
        when(orderRepository.findUnpaidOrderIdsByUserOrderByIdAsc(USER_ID))
                .thenReturn(List.of());

        AdminBanUserResponse banRes = adminUserService.banUser(adminUser, USER_ID, "Vi pham");
        assertThat(banRes.status()).isEqualTo(UserStatus.BANNED);

        verify(userRepository, times(1)).banUserWithReason(USER_ID, UserStatus.BANNED, NOW, "Vi pham");
        verify(refreshTokenService).revokeAllForUser(USER_ID);

        activeUser.setStatus(UserStatus.BANNED);
        AdminUnbanUserResponse unbanRes = adminUserService.unbanUser(adminUser, USER_ID, "Mo khoa");
        assertThat(unbanRes.status()).isEqualTo(UserStatus.ACTIVE);
        verify(userRepository).unbanUserAndClearBanFields(USER_ID, UserStatus.ACTIVE);
        verify(userRepository, times(1)).banUserWithReason(USER_ID, UserStatus.BANNED, NOW, "Vi pham");
    }

    @Test
    @DisplayName("unbanUser: transitions BANNED -> ACTIVE and clears ban fields; supports resetWarnings=true")
    void unbanUser_SuccessAndInvalidTransition() {
        activeUser.setStatus(UserStatus.BANNED);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(activeUser));

        AdminUnbanUserResponse res = adminUserService.unbanUser(adminUser, USER_ID, "Mo khoa", true);
        assertThat(res.id()).isEqualTo(USER_ID);
        assertThat(res.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(activeUser.getTokenVersion()).isEqualTo(2);
        verify(userRepository).unbanUserAndClearBanFields(USER_ID, UserStatus.ACTIVE);
        verify(userRepository).updateWarningCount(USER_ID, 0);

        activeUser.setStatus(UserStatus.ACTIVE);
        assertThatThrownBy(() -> adminUserService.unbanUser(adminUser, USER_ID, null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.INVALID_STATUS_TRANSITION);
    }

    @Test
    @DisplayName("Non-admin caller gets FORBIDDEN and invalid sort gets VALIDATION_ERROR")
    void securityAndSortWhitelist() {
        assertThatThrownBy(() -> adminUserService.getUsers(regularUser, null, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        assertThatThrownBy(() -> adminUserService.getUsers(adminUser, null, null, null, PageRequest.of(0, 10, Sort.by("passwordHash"))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
