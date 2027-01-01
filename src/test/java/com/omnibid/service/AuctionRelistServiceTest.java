package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auction.AuctionDetailResponse;
import com.omnibid.dto.auction.RelistAuctionRequest;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserStatus;
import com.omnibid.mapper.AuctionMapper;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.service.impl.AuctionRelistServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuctionRelistServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-01T10:00:00Z");

    @Mock private AuctionRepository auctionRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ProductRepository productRepository;
    @Mock private ProductImageRepository productImageRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuctionMapper auctionMapper;

    private AuctionRelistServiceImpl relistService;
    private User verifiedSeller;

    @BeforeEach
    void setUp() {
        relistService = new AuctionRelistServiceImpl(
                auctionRepository,
                orderRepository,
                productRepository,
                productImageRepository,
                userRepository,
                auctionMapper,
                new AppProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        verifiedSeller = User.builder()
                .id(10L)
                .status(UserStatus.ACTIVE)
                .emailVerifiedAt(NOW.minus(Duration.ofDays(1)))
                .build();
    }

    @Test
    @DisplayName("relistAuction: đăng lại từ UNSOLD kế thừa giá gốc và gắn relistedFromAuctionId")
    void relistFromUnsold_InheritsPricesAndSetsRelistedFrom() {
        Auction source = Auction.builder()
                .id(50L).productId(5L).sellerId(10L).status(AuctionStatus.UNSOLD)
                .startPrice(BigDecimal.valueOf(500_000))
                .bidIncrement(BigDecimal.valueOf(50_000))
                .reservePrice(BigDecimal.valueOf(800_000))
                .startTime(NOW.minus(Duration.ofHours(5)))
                .endTime(NOW.minus(Duration.ofHours(1)))
                .build();
        Product product = Product.builder().id(5L).sellerId(10L).status(ProductStatus.AVAILABLE).build();

        when(userRepository.findById(10L)).thenReturn(Optional.of(verifiedSeller));
        when(auctionRepository.findById(50L)).thenReturn(Optional.of(source));
        when(productRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(product));
        when(productImageRepository.countByProductId(5L)).thenReturn(2L);
        when(auctionRepository.findFirstByProductIdAndStatusIn(eq(5L), any())).thenReturn(Optional.empty());
        when(auctionRepository.saveAndFlush(any(Auction.class))).thenAnswer(inv -> {
            Auction a = inv.getArgument(0);
            a.setId(51L);
            return a;
        });
        when(auctionMapper.toDetail(any(Auction.class), eq(product), eq(10L)))
                .thenReturn(mock(AuctionDetailResponse.class));

        relistService.relistAuction(10L, 50L, null);

        ArgumentCaptor<Auction> captor = ArgumentCaptor.forClass(Auction.class);
        verify(auctionRepository).saveAndFlush(captor.capture());
        Auction created = captor.getValue();
        assertThat(created.getRelistedFromAuctionId()).isEqualTo(50L);
        assertThat(created.getStartPrice()).isEqualByComparingTo("500000");
        assertThat(created.getBidIncrement()).isEqualByComparingTo("50000");
        assertThat(created.getReservePrice()).isEqualByComparingTo("800000");
        assertThat(created.getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
        assertThat(product.getStatus()).isEqualTo(ProductStatus.IN_AUCTION);
    }

    @Test
    @DisplayName("relistAuction: cho phép đăng lại từ ENDED khi đơn hàng EXPIRED và cho phép override giá")
    void relistFromEndedWithExpiredOrder_AllowsOverride() {
        Auction source = Auction.builder()
                .id(60L).productId(6L).sellerId(10L).status(AuctionStatus.ENDED)
                .startPrice(BigDecimal.valueOf(500_000))
                .bidIncrement(BigDecimal.valueOf(50_000))
                .startTime(NOW.minus(Duration.ofDays(3)))
                .endTime(NOW.minus(Duration.ofDays(2)))
                .build();
        Order expiredOrder = Order.builder().id(600L).auctionId(60L).status(OrderStatus.EXPIRED).build();
        Product product = Product.builder().id(6L).sellerId(10L).status(ProductStatus.AVAILABLE).build();

        when(userRepository.findById(10L)).thenReturn(Optional.of(verifiedSeller));
        when(auctionRepository.findById(60L)).thenReturn(Optional.of(source));
        when(orderRepository.findByAuctionId(60L)).thenReturn(Optional.of(expiredOrder));
        when(productRepository.findByIdForUpdate(6L)).thenReturn(Optional.of(product));
        when(productImageRepository.countByProductId(6L)).thenReturn(1L);
        when(auctionRepository.findFirstByProductIdAndStatusIn(eq(6L), any())).thenReturn(Optional.empty());
        when(auctionRepository.saveAndFlush(any(Auction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(auctionMapper.toDetail(any(Auction.class), eq(product), eq(10L)))
                .thenReturn(mock(AuctionDetailResponse.class));

        RelistAuctionRequest req = new RelistAuctionRequest(
                NOW.plus(Duration.ofMinutes(30)),
                NOW.plus(Duration.ofHours(4)),
                BigDecimal.valueOf(450_000),
                BigDecimal.valueOf(25_000),
                null
        );

        relistService.relistAuction(10L, 60L, req);

        ArgumentCaptor<Auction> captor = ArgumentCaptor.forClass(Auction.class);
        verify(auctionRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getStartPrice()).isEqualByComparingTo("450000");
        assertThat(captor.getValue().getBidIncrement()).isEqualByComparingTo("25000");
        assertThat(captor.getValue().getRelistedFromAuctionId()).isEqualTo(60L);
    }

    @Test
    @DisplayName("relistAuction: chặn ACTIVE, ENDED có đơn COMPLETED, product không AVAILABLE và người khác")
    void relistAuction_RejectsIneligibleStates() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(verifiedSeller));

        Auction active = Auction.builder().id(70L).productId(7L).sellerId(10L).status(AuctionStatus.ACTIVE).build();
        when(auctionRepository.findById(70L)).thenReturn(Optional.of(active));
        assertThatThrownBy(() -> relistService.relistAuction(10L, 70L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.AUCTION_NOT_RELISTABLE);

        Auction endedPaid = Auction.builder().id(71L).productId(7L).sellerId(10L).status(AuctionStatus.ENDED).build();
        when(auctionRepository.findById(71L)).thenReturn(Optional.of(endedPaid));
        when(orderRepository.findByAuctionId(71L))
                .thenReturn(Optional.of(Order.builder().id(710L).status(OrderStatus.COMPLETED).build()));
        assertThatThrownBy(() -> relistService.relistAuction(10L, 71L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.AUCTION_NOT_RELISTABLE);

        Auction cancelled = Auction.builder().id(72L).productId(7L).sellerId(10L).status(AuctionStatus.CANCELLED).build();
        Product soldProduct = Product.builder().id(7L).sellerId(10L).status(ProductStatus.SOLD).build();
        when(auctionRepository.findById(72L)).thenReturn(Optional.of(cancelled));
        when(productRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(soldProduct));
        assertThatThrownBy(() -> relistService.relistAuction(10L, 72L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.AUCTION_NOT_RELISTABLE);

        Auction otherOwner = Auction.builder().id(73L).productId(8L).sellerId(99L).status(AuctionStatus.UNSOLD).build();
        when(auctionRepository.findById(73L)).thenReturn(Optional.of(otherOwner));
        assertThatThrownBy(() -> relistService.relistAuction(10L, 73L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
