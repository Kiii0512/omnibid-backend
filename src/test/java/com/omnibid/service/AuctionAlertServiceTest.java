package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserAuctionViewRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.test.DirectTransactionTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuctionAlertServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private BidRepository bidRepository;
    @Mock
    private UserAuctionViewRepository userAuctionViewRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private NotificationService notificationService;
    @Mock
    private EmailService emailService;
    @Mock
    private OrderService orderService;
    @Mock
    private WebSocketPublisher webSocketPublisher;

    private AuctionAlertService alertService;
    private AppProperties appProperties;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.setFrontendUrl("https://omnibid.vn/");
        alertService = new AuctionAlertService(
                new DirectTransactionTemplate(),
                auctionRepository,
                bidRepository,
                userAuctionViewRepository,
                orderRepository,
                productRepository,
                userRepository,
                notificationService,
                emailService,
                appProperties,
                clock
        );
    }

    @Test
    @DisplayName("notifyEndingSoonAuctions: gửi đúng 1 lần cho bidder + viewer hợp lệ (loại seller & user BANNED) và gắn endingSoonNotifiedAt")
    void notifyEndingSoon_SendsOnceAndExcludesSellerAndBanned() {
        Auction auction = Auction.builder()
                .id(10L).productId(100L).sellerId(2L).status(AuctionStatus.ACTIVE)
                .startTime(NOW.minus(2, ChronoUnit.HOURS))
                .endTime(NOW.plus(15, ChronoUnit.MINUTES))
                .endingSoonNotifiedAt(null)
                .build();

        when(auctionRepository.findIdsPendingEndingSoonNotification(eq(NOW), any(), any(Pageable.class)))
                .thenReturn(List.of(10L));
        when(auctionRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(auction));
        when(bidRepository.findDistinctBidderIdsByAuctionId(10L)).thenReturn(List.of(4L, 5L));
        when(userAuctionViewRepository.findDistinctUserIdsByAuctionIdAndLastViewedAtGreaterThanEqual(eq(10L), any()))
                .thenReturn(List.of(2L, 5L, 6L, 7L)); // 2=seller, 5=duplicate, 6=active viewer, 7=banned
        when(productRepository.findById(100L))
                .thenReturn(Optional.of(Product.builder().id(100L).title("Seiko Pogue").build()));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(4L).role(UserRole.USER).status(UserStatus.ACTIVE).build(),
                User.builder().id(5L).role(UserRole.USER).status(UserStatus.ACTIVE).build(),
                User.builder().id(6L).role(UserRole.USER).status(UserStatus.ACTIVE).build(),
                User.builder().id(7L).role(UserRole.USER).status(UserStatus.BANNED).build()
        ));

        alertService.notifyEndingSoonAuctions();

        assertThat(auction.getEndingSoonNotifiedAt()).isEqualTo(NOW);
        verify(notificationService).notify(eq(4L), eq(NotificationType.AUCTION_ENDING_SOON), anyString(), anyString(), eq("AUCTION"), eq(10L));
        verify(notificationService).notify(eq(5L), eq(NotificationType.AUCTION_ENDING_SOON), anyString(), anyString(), eq("AUCTION"), eq(10L));
        verify(notificationService).notify(eq(6L), eq(NotificationType.AUCTION_ENDING_SOON), anyString(), anyString(), eq("AUCTION"), eq(10L));
        verify(notificationService, never()).notify(eq(2L), any(), any(), any(), any(), any());
        verify(notificationService, never()).notify(eq(7L), any(), any(), any(), any(), any());

        // Second invocation sees endingSoonNotifiedAt != null -> does not resend
        alertService.notifyEndingSoonOne(10L, NOW, NOW.plus(30, ChronoUnit.MINUTES));
        verify(notificationService, times(3)).notify(any(), eq(NotificationType.AUCTION_ENDING_SOON), anyString(), anyString(), eq("AUCTION"), eq(10L));
    }

    @Test
    @DisplayName("dispatchWinnerPaymentEmail: gửi thành công -> stamp winnerEmailSentAt; lỗi SMTP -> không làm crash luồng")
    void dispatchWinnerPaymentEmail_StampsOnSuccessAndResilientToSmtpFailure() {
        Order order = Order.builder()
                .id(88L).auctionId(10L).productId(100L).buyerId(4L).sellerId(2L)
                .finalPrice(BigDecimal.valueOf(2_500_000))
                .status(OrderStatus.PENDING_PAYMENT)
                .paymentDeadline(NOW.plus(48, ChronoUnit.HOURS))
                .winnerEmailSentAt(null)
                .build();
        User winner = User.builder().id(4L).fullName("Minh Cường").email("cuong@omnibid.local")
                .role(UserRole.USER).status(UserStatus.ACTIVE).build();
        Product product = Product.builder().id(100L).title("Canon AE-1").build();

        when(orderRepository.findById(88L)).thenReturn(Optional.of(order));
        when(userRepository.findById(4L)).thenReturn(Optional.of(winner));
        when(productRepository.findById(100L)).thenReturn(Optional.of(product));

        // 1. SMTP throws exception -> does not throw out, does not stamp winnerEmailSentAt
        when(emailService.sendWinnerPaymentEmail(any())).thenThrow(new RuntimeException("SMTP down"));
        assertThatCode(() -> alertService.dispatchWinnerPaymentEmail(88L)).doesNotThrowAnyException();
        verify(orderRepository, never()).markWinnerEmailSentIfNull(any(), any());

        // 2. SMTP succeeds -> stamps winnerEmailSentAt and builds exact FE URL
        reset(emailService);
        when(emailService.sendWinnerPaymentEmail(any())).thenReturn(true);
        alertService.dispatchWinnerPaymentEmail(88L);

        ArgumentCaptor<EmailService.WinnerPaymentEmailPayload> captor =
                ArgumentCaptor.forClass(EmailService.WinnerPaymentEmailPayload.class);
        verify(emailService).sendWinnerPaymentEmail(captor.capture());
        assertThat(captor.getValue().paymentUrl()).isEqualTo("https://omnibid.vn/orders/88");
        assertThat(captor.getValue().orderId()).isEqualTo(88L);
        verify(orderRepository).markWinnerEmailSentIfNull(88L, NOW);
    }

    @Test
    @DisplayName("AuctionCloser gọi dispatchWinnerPaymentEmail sau COMMIT khi phiên kết thúc có người thắng")
    void auctionCloser_DispatchesWinnerEmailAfterCommit() {
        AuctionAlertService mockAlertService = mock(AuctionAlertService.class);
        AuctionCloser closer = new AuctionCloser(
                new DirectTransactionTemplate(),
                auctionRepository,
                productRepository,
                userRepository,
                orderService,
                webSocketPublisher,
                notificationService,
                new AfterCommitExecutor(),
                mockAlertService,
                clock
        );

        Auction auction = Auction.builder()
                .id(10L).productId(100L).sellerId(2L).status(AuctionStatus.ACTIVE)
                .startPrice(BigDecimal.valueOf(1_000_000))
                .bidIncrement(BigDecimal.valueOf(100_000))
                .currentPrice(BigDecimal.valueOf(1_500_000))
                .highestBidderId(4L).bidCount(2)
                .startTime(NOW.minus(2, ChronoUnit.HOURS))
                .endTime(NOW.minus(1, ChronoUnit.MINUTES))
                .build();
        User leader = User.builder().id(4L).fullName("Cường").status(UserStatus.ACTIVE).build();
        Order order = Order.builder().id(88L).auctionId(10L).buyerId(4L).paymentDeadline(NOW.plus(48, ChronoUnit.HOURS)).build();

        when(auctionRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(auction));
        when(userRepository.findById(4L)).thenReturn(Optional.of(leader));
        when(orderService.createFromAuction(auction, NOW)).thenReturn(order);
        when(productRepository.findByIdForUpdate(100L)).thenReturn(Optional.empty());
        when(productRepository.findById(100L)).thenReturn(Optional.empty());

        closer.doClose(10L, NOW);

        verify(mockAlertService).dispatchWinnerPaymentEmail(88L);
    }

    @Test
    @DisplayName("LeaderEndingSoonPolicy: kiểm tra chính xác ranh giới 3 mốc 4h59m->3p, 5h00m->2h, 24h00m->2h, 24h01m->5h và phiên 2p")
    void leaderEndingSoonPolicy_BoundariesAndShortAuctionEdgeCase() {
        Duration s = Duration.ofMinutes(3);
        Duration m = Duration.ofHours(2);
        Duration l = Duration.ofHours(5);

        // 4h59m -> lead 3m
        assertThat(LeaderEndingSoonPolicy.resolveLeadTime(Duration.ofMinutes(299), s, m, l)).isEqualTo(s);
        Instant start4h59 = NOW.minus(Duration.ofMinutes(295)).minusSeconds(59); // remaining = 3m01s
        Instant end4h59 = start4h59.plus(Duration.ofMinutes(299));
        assertThat(LeaderEndingSoonPolicy.isEligible(start4h59, end4h59, NOW, s, m, l)).isFalse();
        assertThat(LeaderEndingSoonPolicy.isEligible(start4h59, end4h59, end4h59.minus(Duration.ofMinutes(3)), s, m, l)).isTrue();

        // 5h00m (inclusive) -> lead 2h
        assertThat(LeaderEndingSoonPolicy.resolveLeadTime(Duration.ofHours(5), s, m, l)).isEqualTo(m);
        Instant end5h = NOW.plus(Duration.ofHours(2)).plusSeconds(1);
        Instant start5h = end5h.minus(Duration.ofHours(5));
        assertThat(LeaderEndingSoonPolicy.isEligible(start5h, end5h, NOW, s, m, l)).isFalse();
        assertThat(LeaderEndingSoonPolicy.isEligible(start5h, end5h, end5h.minus(Duration.ofHours(2)), s, m, l)).isTrue();

        // 24h00m (inclusive) -> lead 2h
        assertThat(LeaderEndingSoonPolicy.resolveLeadTime(Duration.ofHours(24), s, m, l)).isEqualTo(m);
        Instant end24h = NOW.plus(Duration.ofMinutes(121));
        Instant start24h = end24h.minus(Duration.ofHours(24));
        assertThat(LeaderEndingSoonPolicy.isEligible(start24h, end24h, NOW, s, m, l)).isFalse();
        assertThat(LeaderEndingSoonPolicy.isEligible(start24h, end24h, end24h.minus(Duration.ofHours(2)), s, m, l)).isTrue();

        // 24h01m -> lead 5h
        assertThat(LeaderEndingSoonPolicy.resolveLeadTime(Duration.ofMinutes(1441), s, m, l)).isEqualTo(l);
        Instant end24h01 = NOW.plus(Duration.ofHours(5)).plusSeconds(1);
        Instant start24h01 = end24h01.minus(Duration.ofMinutes(1441));
        assertThat(LeaderEndingSoonPolicy.isEligible(start24h01, end24h01, NOW, s, m, l)).isFalse();
        assertThat(LeaderEndingSoonPolicy.isEligible(start24h01, end24h01, end24h01.minus(Duration.ofHours(5)), s, m, l)).isTrue();

        // Edge case: phiên test 2 phút (< lead 3 phút) -> remaining 1m30s vẫn đủ điều kiện
        Instant start2m = NOW.minusSeconds(30);
        Instant end2m = start2m.plus(Duration.ofMinutes(2));
        assertThat(LeaderEndingSoonPolicy.isEligible(start2m, end2m, NOW, s, m, l)).isTrue();
        assertThat(LeaderEndingSoonPolicy.isEligible(start2m, end2m, end2m, s, m, l)).isFalse();
    }

    @Test
    @DisplayName("notifyLeadersEndingSoon: chưa có bid thì KHÔNG đánh dấu cờ; ngay sau khi có bid ở nhịp kế tiếp sẽ gửi và đánh dấu atomic")
    void notifyLeadersEndingSoon_NoBidDoesNotStamp_ThenSendsOnceAfterBidArrives() {
        Auction auction = Auction.builder()
                .id(20L).productId(200L).sellerId(2L).status(AuctionStatus.ACTIVE)
                .startPrice(BigDecimal.valueOf(1_000_000))
                .currentPrice(BigDecimal.valueOf(1_000_000))
                .highestBidderId(null)
                .bidCount(0)
                .startTime(NOW.minus(Duration.ofMinutes(58)))
                .endTime(NOW.plus(Duration.ofMinutes(2))) // 1h auction (<5h), inside 3m window
                .leaderEndingSoonEmailSentAt(null)
                .build();

        when(auctionRepository.findIdsPendingLeaderEndingSoonEmail(eq(NOW), eq(NOW.plus(Duration.ofHours(5))), any(Pageable.class)))
                .thenReturn(List.of(20L));
        when(auctionRepository.findById(20L)).thenReturn(Optional.of(auction));

        // Tick 1: chưa có bid -> bỏ qua, KHÔNG mark cờ
        alertService.notifyLeadersEndingSoon();
        verify(auctionRepository, never()).markLeaderEndingSoonEmailSentIfNull(any(), any());
        verify(emailService, never()).sendLeaderEndingSoonEmail(any());

        // Người mua đặt giá -> Tick 2 gửi email & mark cờ atomic
        auction.setHighestBidderId(4L);
        auction.setBidCount(1);
        auction.setCurrentPrice(BigDecimal.valueOf(1_200_000));
        when(productRepository.findById(200L)).thenReturn(Optional.of(Product.builder().id(200L).title("Rolex Datejust").build()));
        when(userRepository.findById(4L)).thenReturn(Optional.of(User.builder()
                .id(4L).fullName("Cường").email("cuong@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build()));
        when(auctionRepository.markLeaderEndingSoonEmailSentIfNull(20L, NOW)).thenReturn(1);

        alertService.notifyLeadersEndingSoon();

        ArgumentCaptor<EmailService.LeaderEndingSoonEmailPayload> captor =
                ArgumentCaptor.forClass(EmailService.LeaderEndingSoonEmailPayload.class);
        verify(auctionRepository, times(1)).markLeaderEndingSoonEmailSentIfNull(20L, NOW);
        verify(emailService, times(1)).sendLeaderEndingSoonEmail(captor.capture());
        assertThat(captor.getValue().auctionUrl()).isEqualTo("https://omnibid.vn/auctions/20");
        assertThat(captor.getValue().leadingPrice()).isEqualByComparingTo("1200000");
        assertThat(captor.getValue().remainingLabel()).isEqualTo("~2 phút");

        // Tick 3: nếu worker khác đã claim (rowsUpdated = 0) hoặc cờ đã set -> không gửi trùng
        when(auctionRepository.markLeaderEndingSoonEmailSentIfNull(20L, NOW)).thenReturn(0);
        alertService.notifyLeadersEndingSoon();
        verify(emailService, times(1)).sendLeaderEndingSoonEmail(any());
    }

    @Test
    @DisplayName("notifyLeadersEndingSoon: bỏ qua user BANNED, chạy qua afterCommitExecutor và lỗi SMTP không làm crash scheduler")
    void notifyLeadersEndingSoon_SkipsBannedLeaderAndRunsAfterCommitResilientToSmtpError() {
        AfterCommitExecutor spyAfterCommit = spy(new AfterCommitExecutor());
        AuctionAlertService serviceWithSpy = new AuctionAlertService(
                new DirectTransactionTemplate(),
                auctionRepository,
                bidRepository,
                userAuctionViewRepository,
                orderRepository,
                productRepository,
                userRepository,
                null,
                notificationService,
                emailService,
                spyAfterCommit,
                appProperties,
                clock
        );

        Auction bannedLeaderAuction = Auction.builder()
                .id(30L).productId(300L).sellerId(2L).status(AuctionStatus.ACTIVE)
                .currentPrice(BigDecimal.valueOf(5_000_000))
                .highestBidderId(7L).bidCount(2)
                .startTime(NOW.minus(Duration.ofHours(10)))
                .endTime(NOW.plus(Duration.ofHours(1))) // 11h auction -> lead 2h, eligible
                .build();
        Auction activeLeaderAuction = Auction.builder()
                .id(31L).productId(301L).sellerId(2L).status(AuctionStatus.ACTIVE)
                .currentPrice(BigDecimal.valueOf(9_000_000))
                .highestBidderId(4L).bidCount(3)
                .startTime(NOW.minus(Duration.ofHours(30)))
                .endTime(NOW.plus(Duration.ofHours(4))) // 34h auction -> lead 5h, eligible
                .build();

        when(auctionRepository.findIdsPendingLeaderEndingSoonEmail(eq(NOW), any(), any(Pageable.class)))
                .thenReturn(List.of(30L, 31L));
        when(auctionRepository.findById(30L)).thenReturn(Optional.of(bannedLeaderAuction));
        when(auctionRepository.findById(31L)).thenReturn(Optional.of(activeLeaderAuction));
        when(productRepository.findById(300L)).thenReturn(Optional.of(Product.builder().id(300L).title("Item A").build()));
        when(productRepository.findById(301L)).thenReturn(Optional.of(Product.builder().id(301L).title("Item B").build()));
        when(userRepository.findById(7L)).thenReturn(Optional.of(User.builder()
                .id(7L).email("banned@omnibid.local").status(UserStatus.BANNED).build()));
        when(userRepository.findById(4L)).thenReturn(Optional.of(User.builder()
                .id(4L).fullName("Cường").email("cuong@omnibid.local").status(UserStatus.ACTIVE).build()));
        when(auctionRepository.markLeaderEndingSoonEmailSentIfNull(31L, NOW)).thenReturn(1);
        when(emailService.sendLeaderEndingSoonEmail(any())).thenThrow(new RuntimeException("SMTP timeout"));

        assertThatCode(serviceWithSpy::notifyLeadersEndingSoon).doesNotThrowAnyException();

        verify(auctionRepository, never()).markLeaderEndingSoonEmailSentIfNull(eq(30L), any());
        verify(auctionRepository).markLeaderEndingSoonEmailSentIfNull(31L, NOW);
        verify(spyAfterCommit, times(1)).runAfterCommit(any());
        verify(emailService, times(1)).sendLeaderEndingSoonEmail(any());
    }
}
