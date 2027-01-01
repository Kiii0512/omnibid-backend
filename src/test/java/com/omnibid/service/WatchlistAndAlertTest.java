package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.watchlist.WatchlistResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.entity.Watchlist;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.mapper.AuctionMapper;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserAuctionViewRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.WatchlistRepository;
import com.omnibid.service.impl.WatchlistServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WatchlistAndAlertTest {

    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");

    @Mock private WatchlistRepository watchlistRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private ProductRepository productRepository;
    @Mock private AuctionMapper auctionMapper;
    @Mock private BidRepository bidRepository;
    @Mock private UserAuctionViewRepository userAuctionViewRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private EmailService emailService;
    @Mock private TransactionTemplate transactionTemplate;

    private WatchlistServiceImpl watchlistService;
    private AuctionAlertService alertService;

    @BeforeEach
    void setUp() {
        watchlistService = new WatchlistServiceImpl(
                watchlistRepository, auctionRepository, productRepository, auctionMapper
        );
        alertService = new AuctionAlertService(
                transactionTemplate,
                auctionRepository,
                bidRepository,
                userAuctionViewRepository,
                orderRepository,
                productRepository,
                userRepository,
                watchlistRepository,
                notificationService,
                emailService,
                new AfterCommitExecutor(),
                new AppProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("watchAuction: idempotent — chỉ tăng watchCount ở lần đầu, chặn tự theo dõi và phiên đã đóng")
    void watchAuction_IdempotentAndGuards() {
        Auction open = Auction.builder()
                .id(100L).productId(10L).sellerId(1L).status(AuctionStatus.ACTIVE).watchCount(2).build();
        Product visible = Product.builder().id(10L).sellerId(1L).status(ProductStatus.IN_AUCTION).build();
        when(auctionRepository.findById(100L)).thenReturn(Optional.of(open));
        when(productRepository.findById(10L)).thenReturn(Optional.of(visible));

        // Self-watch rejected
        assertThatThrownBy(() -> watchlistService.watchAuction(1L, 100L))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.SELF_WATCH_NOT_ALLOWED);

        // First watch inserts and increments
        when(watchlistRepository.existsByUserIdAndAuctionId(2L, 100L)).thenReturn(false);
        WatchlistResponse first = watchlistService.watchAuction(2L, 100L);
        assertThat(first.isWatching()).isTrue();
        assertThat(first.watchCount()).isEqualTo(3);
        verify(watchlistRepository).saveAndFlush(any(Watchlist.class));
        verify(auctionRepository).incrementWatchCount(100L);

        // Repeat watch is idempotent (no second increment)
        open.setWatchCount(3);
        when(watchlistRepository.existsByUserIdAndAuctionId(2L, 100L)).thenReturn(true);
        WatchlistResponse second = watchlistService.watchAuction(2L, 100L);
        assertThat(second.isWatching()).isTrue();
        assertThat(second.watchCount()).isEqualTo(3);
        verify(auctionRepository, times(1)).incrementWatchCount(100L);

        // Closed auction rejected
        Auction ended = Auction.builder()
                .id(101L).productId(10L).sellerId(1L).status(AuctionStatus.ENDED).build();
        when(auctionRepository.findById(101L)).thenReturn(Optional.of(ended));
        assertThatThrownBy(() -> watchlistService.watchAuction(2L, 101L))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.AUCTION_NOT_WATCHABLE);
    }

    @Test
    @DisplayName("unwatchAuction: idempotent — chỉ giảm watchCount khi có bản ghi bị xóa")
    void unwatchAuction_Idempotent() {
        Auction open = Auction.builder().id(100L).watchCount(2).build();
        when(auctionRepository.findById(100L)).thenReturn(Optional.of(open));
        when(watchlistRepository.deleteByUserIdAndAuctionId(2L, 100L)).thenReturn(1, 0);

        WatchlistResponse first = watchlistService.unwatchAuction(2L, 100L);
        assertThat(first.isWatching()).isFalse();
        assertThat(first.watchCount()).isEqualTo(1);
        verify(auctionRepository, times(1)).decrementWatchCount(100L);

        open.setWatchCount(1);
        WatchlistResponse second = watchlistService.unwatchAuction(2L, 100L);
        assertThat(second.isWatching()).isFalse();
        assertThat(second.watchCount()).isEqualTo(1);
        verify(auctionRepository, times(1)).decrementWatchCount(100L);
    }

    @Test
    @DisplayName("notifyEndingSoonOne: gộp người theo dõi và khử trùng lặp với bidder")
    void notifyEndingSoonOne_IncludesAndDedupsWatchers() {
        Auction active = Auction.builder()
                .id(200L).productId(20L).sellerId(1L)
                .status(AuctionStatus.ACTIVE)
                .endTime(NOW.plus(Duration.ofMinutes(10)))
                .build();
        when(auctionRepository.findByIdForUpdate(200L)).thenReturn(Optional.of(active));
        when(bidRepository.findDistinctBidderIdsByAuctionId(200L)).thenReturn(List.of(2L));
        when(userAuctionViewRepository.findDistinctUserIdsByAuctionIdAndLastViewedAtGreaterThanEqual(eq(200L), any()))
                .thenReturn(List.of());
        when(watchlistRepository.findDistinctUserIdsByAuctionId(200L)).thenReturn(List.of(2L, 3L));
        when(productRepository.findById(20L)).thenReturn(Optional.of(Product.builder().id(20L).title("Đồng hồ").build()));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(2L).role(UserRole.USER).status(UserStatus.ACTIVE).build(),
                User.builder().id(3L).role(UserRole.USER).status(UserStatus.ACTIVE).build()
        ));

        alertService.notifyEndingSoonOne(200L, NOW, NOW.plus(Duration.ofMinutes(30)));

        verify(notificationService, times(1))
                .notify(eq(2L), eq(NotificationType.AUCTION_ENDING_SOON), anyString(), anyString(), eq("AUCTION"), eq(200L));
        verify(notificationService, times(1))
                .notify(eq(3L), eq(NotificationType.AUCTION_ENDING_SOON), anyString(), anyString(), eq("AUCTION"), eq(200L));
    }

    @Test
    @DisplayName("notifyOpeningSoonOne: khóa atomic cờ opening_soon_notified_at, chỉ gửi người theo dõi ACTIVE")
    void notifyOpeningSoonOne_AtomicClaimAndSkipsBanned() {
        Auction scheduled = Auction.builder()
                .id(300L).productId(30L).sellerId(1L)
                .status(AuctionStatus.SCHEDULED)
                .startTime(NOW.plus(Duration.ofMinutes(10)))
                .build();
        when(auctionRepository.findById(300L)).thenReturn(Optional.of(scheduled));
        when(productRepository.findById(30L)).thenReturn(Optional.of(
                Product.builder().id(30L).title("Máy ảnh phim").status(ProductStatus.IN_AUCTION).build()
        ));
        when(watchlistRepository.findDistinctUserIdsByAuctionId(300L)).thenReturn(List.of(1L, 2L, 3L));
        when(auctionRepository.markOpeningSoonNotifiedIfNull(300L, NOW)).thenReturn(1);
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(2L).role(UserRole.USER).status(UserStatus.ACTIVE).build(),
                User.builder().id(3L).role(UserRole.USER).status(UserStatus.BANNED).build()
        ));

        alertService.notifyOpeningSoonOne(300L, NOW, NOW.plus(Duration.ofMinutes(15)));

        verify(notificationService, times(1))
                .notify(eq(2L), eq(NotificationType.WATCHLIST_STARTING_SOON), anyString(), anyString(), eq("AUCTION"), eq(300L));
        verify(notificationService, never()).notify(eq(3L), any(), any(), any(), any(), any());
        verify(notificationService, never()).notify(eq(1L), any(), any(), any(), any(), any());
    }
}
