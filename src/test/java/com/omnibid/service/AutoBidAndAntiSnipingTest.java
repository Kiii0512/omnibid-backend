package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auction.AuctionDetailResponse;
import com.omnibid.dto.bid.AutoBidRequest;
import com.omnibid.dto.bid.AutoBidResponse;
import com.omnibid.dto.bid.BidHistoryItem;
import com.omnibid.dto.bid.BidRequest;
import com.omnibid.dto.bid.PlaceBidResponse;
import com.omnibid.dto.websocket.AuctionEvent;
import com.omnibid.entity.Auction;
import com.omnibid.entity.AutoBid;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.AutoBidStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserStatus;
import com.omnibid.mapper.AuctionMapper;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.AutoBidRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.impl.AutoBidServiceImpl;
import com.omnibid.service.impl.BidServiceImpl;
import com.omnibid.service.impl.ProxyBidResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AutoBidAndAntiSnipingTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private AutoBidRepository autoBidRepository;
    @Mock
    private BidRepository bidRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private ProductImageRepository productImageRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private WebSocketPublisher webSocketPublisher;
    @Mock
    private NotificationService notificationService;

    private AppProperties appProperties;
    private ProxyBidResolver proxyBidResolver;
    private AutoBidServiceImpl autoBidService;
    private BidServiceImpl bidService;

    private Product product;
    private Auction auction;
    private User userA;
    private User userB;
    private User bannedUser;
    private AtomicLong bidIdSeq;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getAuction().setAntiSnipeWindowSeconds(120);
        appProperties.getAuction().setAntiSnipeExtendSeconds(120);
        appProperties.getAuction().setAntiSnipeMaxExtensions(3);

        proxyBidResolver = new ProxyBidResolver(autoBidRepository, bidRepository, userRepository, appProperties);
        autoBidService = new AutoBidServiceImpl(
                auctionRepository, autoBidRepository, bidRepository, productRepository, userRepository,
                proxyBidResolver, notificationService, webSocketPublisher, clock
        );
        bidService = new BidServiceImpl(
                auctionRepository, bidRepository, productRepository, productImageRepository,
                orderRepository, userRepository, webSocketPublisher, notificationService, proxyBidResolver, clock
        );

        bidIdSeq = new AtomicLong(100L);
        lenient().when(bidRepository.save(any(Bid.class))).thenAnswer(inv -> {
            Bid b = inv.getArgument(0);
            if (b.getId() == null) b.setId(bidIdSeq.incrementAndGet());
            if (b.getCreatedAt() == null) b.setCreatedAt(NOW);
            return b;
        });
        lenient().when(autoBidRepository.saveAndFlush(any(AutoBid.class))).thenAnswer(inv -> {
            AutoBid ab = inv.getArgument(0);
            if (ab.getId() == null) ab.setId(500L + ab.getUserId());
            return ab;
        });
        lenient().when(autoBidRepository.save(any(AutoBid.class))).thenAnswer(inv -> inv.getArgument(0));

        product = Product.builder().id(10L).sellerId(1L).title("Rolex Submariner").status(ProductStatus.IN_AUCTION).build();
        auction = Auction.builder()
                .id(100L).productId(10L).sellerId(1L)
                .startPrice(BigDecimal.valueOf(1000))
                .bidIncrement(BigDecimal.valueOf(100))
                .currentPrice(BigDecimal.valueOf(1000))
                .bidCount(0)
                .startTime(NOW.minus(1, ChronoUnit.HOURS))
                .endTime(NOW.plus(1, ChronoUnit.HOURS))
                .status(AuctionStatus.ACTIVE)
                .build();

        userA = User.builder().id(2L).fullName("Nguyen Van An").status(UserStatus.ACTIVE).emailVerifiedAt(NOW).build();
        userB = User.builder().id(3L).fullName("Tran Thi Binh").status(UserStatus.ACTIVE).emailVerifiedAt(NOW).build();
        bannedUser = User.builder().id(4L).fullName("Banned User").status(UserStatus.BANNED).banReason("Vi phạm").emailVerifiedAt(NOW).build();
    }

    @Test
    @DisplayName("Anti-sniping: ngoài cửa sổ không gia hạn; trong cửa sổ gia hạn giữ originalEndTime, giữ nguyên leaderEndingSoonEmailSentAt, dừng ở maxExtensions")
    void antiSniping_WindowMaxExtensionsAndPreservesFlags() {
        Instant leaderEmailSentAt = NOW.minusSeconds(10);
        auction.setLeaderEndingSoonEmailSentAt(leaderEmailSentAt);

        // Outside 120s window (121s remaining) -> no extension
        Instant initialEnd = NOW.plusSeconds(121);
        auction.setEndTime(initialEnd);
        assertThat(auction.tryApplyAntiSnipe(NOW, 120, 120, 2)).isFalse();
        assertThat(auction.getExtensionCount()).isZero();
        assertThat(auction.getOriginalEndTime()).isNull();

        // Inside 120s window (60s remaining) -> 1st extension
        Instant snipeEnd = NOW.plusSeconds(60);
        auction.setEndTime(snipeEnd);
        assertThat(auction.tryApplyAntiSnipe(NOW, 120, 120, 2)).isTrue();
        assertThat(auction.getExtensionCount()).isEqualTo(1);
        assertThat(auction.getOriginalEndTime()).isEqualTo(snipeEnd);
        assertThat(auction.getEndTime()).isEqualTo(snipeEnd.plusSeconds(120));
        assertThat(auction.getLeaderEndingSoonEmailSentAt()).isEqualTo(leaderEmailSentAt);

        // 2nd extension -> originalEndTime stays unchanged
        Instant nearSecondEnd = auction.getEndTime().minusSeconds(30);
        assertThat(auction.tryApplyAntiSnipe(nearSecondEnd, 120, 120, 2)).isTrue();
        assertThat(auction.getExtensionCount()).isEqualTo(2);
        assertThat(auction.getOriginalEndTime()).isEqualTo(snipeEnd);

        // 3rd attempt hits maxExtensions = 2 -> no extension
        Instant nearThirdEnd = auction.getEndTime().minusSeconds(10);
        assertThat(auction.tryApplyAntiSnipe(nearThirdEnd, 120, 120, 2)).isFalse();
        assertThat(auction.getExtensionCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Manual bid vs opponent auto-bid trong cửa sổ anti-snipe: đối thủ tự đẩy giá, chỉ gia hạn đúng 1 lần và không rò rỉ maxAmount")
    void manualBidVsOpponentAutoBid_CountersAndExtendsOnceWithoutLeakingMaxAmount() {
        Instant initialEnd = NOW.plusSeconds(60);
        auction.setEndTime(initialEnd);
        auction.setBidCount(1);
        auction.setCurrentPrice(BigDecimal.valueOf(1000));
        auction.setHighestBidderId(2L);

        AutoBid opponentAuto = AutoBid.builder()
                .id(502L).auctionId(100L).userId(2L)
                .maxAmount(BigDecimal.valueOf(2500))
                .status(AutoBidStatus.ACTIVE).build();

        when(userRepository.findById(3L)).thenReturn(Optional.of(userB));
        when(userRepository.findById(2L)).thenReturn(Optional.of(userA));
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 3L)).thenReturn(Optional.empty());
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 3L)).thenReturn(List.of(opponentAuto));
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 2L)).thenReturn(List.of());

        PlaceBidResponse res = bidService.placeBid(100L, 3L, "Tran Thi Binh", new BidRequest(BigDecimal.valueOf(1500)));

        // Manual bid 1500 -> opponent counters at min(2500, 1500 + 100) = 1600
        assertThat(auction.getHighestBidderId()).isEqualTo(2L);
        assertThat(auction.getCurrentPrice()).isEqualByComparingTo("1600");
        assertThat(auction.getBidCount()).isEqualTo(3);
        // Only extended ONCE despite 2 bids inside the same transaction
        assertThat(auction.getExtensionCount()).isEqualTo(1);
        assertThat(auction.getOriginalEndTime()).isEqualTo(initialEnd);
        assertThat(res.wasExtended()).isTrue();
        assertThat(res.submittedAmount()).isEqualByComparingTo("1500");
        assertThat(res.currentPrice()).isEqualByComparingTo("1600");
        assertThat(res.leading()).isFalse();
        assertThat(res.wasAutoOutbid()).isTrue();

        // Manual bidder gets OUTBID; opponent stayed leader so no OUTBID to opponent
        verify(notificationService).notify(eq(3L), eq(NotificationType.OUTBID), any(), any(), eq("AUCTION"), eq(100L));
        verify(notificationService, never()).notify(eq(2L), eq(NotificationType.OUTBID), any(), any(), any(), any());

        // WebSocket event carries wasExtended=true, extensionCount=1, isAuto=true, and NEVER leaks 2500
        ArgumentCaptor<AuctionEvent> wsCaptor = ArgumentCaptor.forClass(AuctionEvent.class);
        verify(webSocketPublisher).publishAuctionEvent(wsCaptor.capture());
        JsonMapper mapper = JsonMapper.builder().build();
        String wsJson = mapper.writeValueAsString(wsCaptor.getValue());
        assertThat(wsJson)
                .contains("\"wasExtended\":true")
                .contains("\"extensionCount\":1")
                .contains("\"isAuto\":true")
                .doesNotContain("\"auto\":")
                .doesNotContain("2500");
    }

    @Test
    @DisplayName("Auto vs Auto: M > A.maxAmount, M < A.maxAmount, và M == A.maxAmount (hòa ưu tiên người đặt trước)")
    void autoBidDuel_HigherLowerAndTieBreak() {
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(userRepository.findById(2L)).thenReturn(Optional.of(userA));
        when(userRepository.findById(3L)).thenReturn(Optional.of(userB));

        // Scenario 1: A leads at 1000 with max 2000; B sets max 2500 -> A pushed to 2000 (OUTBID), B wins at 2100
        auction.setBidCount(1);
        auction.setCurrentPrice(BigDecimal.valueOf(1000));
        auction.setHighestBidderId(2L);
        AutoBid autoA = AutoBid.builder().id(1L).auctionId(100L).userId(2L).maxAmount(BigDecimal.valueOf(2000)).status(AutoBidStatus.ACTIVE).build();
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 3L)).thenReturn(Optional.empty());
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 3L)).thenReturn(List.of(autoA));
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 3L)).thenReturn(List.of(autoA));

        AutoBidResponse resHigher = autoBidService.upsertAutoBid(100L, new CurrentUser(3L, false), new AutoBidRequest(BigDecimal.valueOf(2500)));
        assertThat(autoA.getStatus()).isEqualTo(AutoBidStatus.OUTBID);
        assertThat(resHigher.status()).isEqualTo(AutoBidStatus.ACTIVE);
        assertThat(resHigher.leading()).isTrue();
        assertThat(auction.getHighestBidderId()).isEqualTo(3L);
        assertThat(auction.getCurrentPrice()).isEqualByComparingTo("2100");

        // Scenario 2: B now leads at 2100 with max 2500; A sets max 2300 (< 2500) -> A pushed to 2300 (OUTBID), B counters at 2400
        AutoBid autoB = AutoBid.builder().id(2L).auctionId(100L).userId(3L).maxAmount(BigDecimal.valueOf(2500)).status(AutoBidStatus.ACTIVE).build();
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 2L)).thenReturn(Optional.of(autoA));
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 2L)).thenReturn(List.of(autoB));
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 3L)).thenReturn(List.of());

        AutoBidResponse resLower = autoBidService.upsertAutoBid(100L, new CurrentUser(2L, false), new AutoBidRequest(BigDecimal.valueOf(2300)));
        assertThat(resLower.status()).isEqualTo(AutoBidStatus.OUTBID);
        assertThat(resLower.leading()).isFalse();
        assertThat(auction.getHighestBidderId()).isEqualTo(3L);
        assertThat(auction.getCurrentPrice()).isEqualByComparingTo("2400");

        // Scenario 3: Tie M == 2500 -> earlier autoB wins at 2500, A becomes OUTBID without infinite loop
        AutoBidResponse resTie = autoBidService.upsertAutoBid(100L, new CurrentUser(2L, false), new AutoBidRequest(BigDecimal.valueOf(2500)));
        assertThat(resTie.status()).isEqualTo(AutoBidStatus.OUTBID);
        assertThat(resTie.leading()).isFalse();
        assertThat(auction.getHighestBidderId()).isEqualTo(3L);
        assertThat(auction.getCurrentPrice()).isEqualByComparingTo("2500");
    }

    @Test
    @DisplayName("Người đang dẫn đầu tự nâng trần >= currentPrice không tạo bid mới; tự đặt tay khi có auto-bid không tự đấu lại mình")
    void leaderRaisesOwnCeiling_AndManualBidDoesNotFightOwnAutoBid() {
        auction.setBidCount(1);
        auction.setCurrentPrice(BigDecimal.valueOf(1200));
        auction.setHighestBidderId(2L);

        AutoBid autoA = AutoBid.builder().id(1L).auctionId(100L).userId(2L).maxAmount(BigDecimal.valueOf(1500)).status(AutoBidStatus.ACTIVE).build();
        when(userRepository.findById(2L)).thenReturn(Optional.of(userA));
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 2L)).thenReturn(Optional.of(autoA));

        // Leader raises own ceiling -> no bid created
        AutoBidResponse raised = autoBidService.upsertAutoBid(100L, new CurrentUser(2L, false), new AutoBidRequest(BigDecimal.valueOf(2000)));
        assertThat(raised.maxAmount()).isEqualByComparingTo("2000");
        assertThat(raised.leading()).isTrue();
        assertThat(auction.getBidCount()).isEqualTo(1);
        verify(bidRepository, never()).save(any());

        // Leader tries to set ceiling below currentPrice -> 409 BID_TOO_LOW
        assertThatThrownBy(() -> autoBidService.upsertAutoBid(100L, new CurrentUser(2L, false), new AutoBidRequest(BigDecimal.valueOf(1100))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.BID_TOO_LOW);

        // Now suppose another user leads at 1300, and A still has active auto-bid 2000 and places manual bid 2100 >= 2000 -> cancels own auto-bid
        auction.setHighestBidderId(3L);
        auction.setCurrentPrice(BigDecimal.valueOf(1300));
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 2L)).thenReturn(List.of());
        bidService.placeBid(100L, 2L, "Nguyen Van An", new BidRequest(BigDecimal.valueOf(2100)));
        assertThat(autoA.getStatus()).isEqualTo(AutoBidStatus.CANCELLED);
        assertThat(auction.getHighestBidderId()).isEqualTo(2L);
        assertThat(auction.getCurrentPrice()).isEqualByComparingTo("2100");
    }

    @Test
    @DisplayName("Bỏ qua auto-bid của user BANNED (đánh dấu CANCELLED), chặn seller/banned/below minNextBid, và cancelAutoBid giữ nguyên bid cũ")
    void skipsBannedOpponentAutoBid_EnforcesGuards_AndCancelKeepsBids() {
        AutoBid bannedAuto = AutoBid.builder().id(9L).auctionId(100L).userId(4L).maxAmount(BigDecimal.valueOf(9000)).status(AutoBidStatus.ACTIVE).build();
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(userRepository.findById(4L)).thenReturn(Optional.of(bannedUser));
        when(userRepository.findById(2L)).thenReturn(Optional.of(userA));
        when(userRepository.findById(1L)).thenReturn(Optional.of(User.builder().id(1L).status(UserStatus.ACTIVE).emailVerifiedAt(NOW).build()));

        // Banned caller rejected
        assertThatThrownBy(() -> autoBidService.upsertAutoBid(100L, new CurrentUser(4L, false), new AutoBidRequest(BigDecimal.valueOf(2000))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.ACCOUNT_BANNED);

        // Seller caller rejected
        assertThatThrownBy(() -> autoBidService.upsertAutoBid(100L, new CurrentUser(1L, false), new AutoBidRequest(BigDecimal.valueOf(2000))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.SELF_BID_NOT_ALLOWED);

        // Below minNextBid rejected
        assertThatThrownBy(() -> autoBidService.upsertAutoBid(100L, new CurrentUser(2L, false), new AutoBidRequest(BigDecimal.valueOf(500))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.BID_TOO_LOW);

        // Active user A places auto-bid 2000 -> banned opponent's auto-bid (9000) is cancelled & skipped, A wins at startPrice 1000
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 2L)).thenReturn(Optional.empty());
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 2L)).thenReturn(List.of(bannedAuto));

        AutoBidResponse res = autoBidService.upsertAutoBid(100L, new CurrentUser(2L, false), new AutoBidRequest(BigDecimal.valueOf(2000)));
        assertThat(bannedAuto.getStatus()).isEqualTo(AutoBidStatus.CANCELLED);
        assertThat(res.leading()).isTrue();
        assertThat(auction.getCurrentPrice()).isEqualByComparingTo("1000");

        // Cancel auto-bid keeps prior bids untouched
        AutoBid activeA = AutoBid.builder().id(502L).auctionId(100L).userId(2L).maxAmount(BigDecimal.valueOf(2000)).status(AutoBidStatus.ACTIVE).build();
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 2L)).thenReturn(Optional.of(activeA));
        autoBidService.cancelAutoBid(100L, new CurrentUser(2L, false));
        assertThat(activeA.getStatus()).isEqualTo(AutoBidStatus.CANCELLED);
        verify(bidRepository, never()).delete(any());
        verify(bidRepository, never()).deleteAll();
    }

    @Test
    @DisplayName("PlaceBidResponse khi không bị auto-bid vượt lại: leading=true, wasAutoOutbid=false, submittedAmount=amount")
    void placeBid_NotOutbidByAutoBid_ReturnsLeadingTrueAndWasAutoOutbidFalse() {
        when(userRepository.findById(3L)).thenReturn(Optional.of(userB));
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 3L)).thenReturn(Optional.empty());
        when(autoBidRepository.findActiveOpponentsOrdered(100L, 3L)).thenReturn(List.of());

        PlaceBidResponse res = bidService.placeBid(100L, 3L, "Tran Thi Binh", new BidRequest(BigDecimal.valueOf(1000)));

        assertThat(res.submittedAmount()).isEqualByComparingTo("1000");
        assertThat(res.currentPrice()).isEqualByComparingTo("1000");
        assertThat(res.leading()).isTrue();
        assertThat(res.wasAutoOutbid()).isFalse();
    }

    @Test
    @DisplayName("AutoBidResponse trả lastAutoBidAmount & lastAutoBidAt từ bid is_auto=true gần nhất của chính caller")
    void getMyAutoBid_PopulatesLastAutoBidAmountAndAt() {
        Instant lastAutoAt = NOW.minusSeconds(45);
        AutoBid autoA = AutoBid.builder().id(502L).auctionId(100L).userId(2L)
                .maxAmount(BigDecimal.valueOf(2500)).status(AutoBidStatus.ACTIVE).build();
        Bid latestAutoBid = Bid.builder().id(888L).auctionId(100L).bidderId(2L)
                .amount(BigDecimal.valueOf(1600)).isAuto(true).createdAt(lastAutoAt).build();

        auction.setHighestBidderId(2L);
        auction.setCurrentPrice(BigDecimal.valueOf(1600));
        auction.setBidCount(3);

        when(auctionRepository.findById(100L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(autoBidRepository.findByAuctionIdAndUserId(100L, 2L)).thenReturn(Optional.of(autoA));
        when(bidRepository.findLatestAutoBidsByAuctionAndBidder(eq(100L), eq(2L), any(Pageable.class)))
                .thenReturn(List.of(latestAutoBid));

        Optional<AutoBidResponse> resOpt = autoBidService.getMyAutoBid(100L, new CurrentUser(2L, false));
        assertThat(resOpt).isPresent();
        AutoBidResponse res = resOpt.get();
        assertThat(res.leading()).isTrue();
        assertThat(res.lastAutoBidAmount()).isEqualByComparingTo("1600");
        assertThat(res.lastAutoBidAt()).isEqualTo(lastAutoAt);
    }

    @Test
    @DisplayName("AuctionDetailResponse tính đúng viewerIsLeading cho người dẫn đầu, người khác và khách ẩn danh, không lộ highestBidderId/maxAmount")
    void auctionDetail_ViewerIsLeadingAndNoPrivacyLeak() {
        auction.setHighestBidderId(2L);
        auction.setCurrentPrice(BigDecimal.valueOf(1600));
        auction.setBidCount(3);
        User sellerUser = User.builder().id(1L).fullName("Seller One").build();

        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(userRepository.findAllById(any())).thenReturn(List.of(sellerUser, userA));
        when(productImageRepository.findByProductIdOrderByIdAsc(10L)).thenReturn(List.of());

        AuctionMapper mapper = new AuctionMapper(
                productRepository, productImageRepository, categoryRepository, userRepository, orderRepository
        );

        AuctionDetailResponse forLeader = mapper.toDetail(auction, 2L);
        AuctionDetailResponse forOther = mapper.toDetail(auction, 3L);
        AuctionDetailResponse forGuest = mapper.toDetail(auction, null);

        assertThat(forLeader.viewerIsLeading()).isTrue();
        assertThat(forOther.viewerIsLeading()).isFalse();
        assertThat(forGuest.viewerIsLeading()).isFalse();

        JsonMapper jsonMapper = JsonMapper.builder().build();
        String json = jsonMapper.writeValueAsString(forOther);
        assertThat(json)
                .contains("\"viewerIsLeading\":false")
                .doesNotContain("highestBidderId")
                .doesNotContain("maxAmount");
    }
}
