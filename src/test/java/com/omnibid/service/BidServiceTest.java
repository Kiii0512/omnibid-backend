package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.bid.BidHistoryItem;
import com.omnibid.dto.bid.BidRequest;
import com.omnibid.dto.bid.MyBidItem;
import com.omnibid.dto.bid.PlaceBidResponse;
import com.omnibid.dto.websocket.AuctionEvent;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionEventType;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.impl.BidServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BidServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T03:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private BidRepository bidRepository;
    @Mock
    private ProductRepository productRepository;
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

    private BidServiceImpl bidService;
    private Auction sampleAuction;
    private Product sampleProduct;

    @BeforeEach
    void setUp() {
        bidService = new BidServiceImpl(
                auctionRepository,
                bidRepository,
                productRepository,
                productImageRepository,
                orderRepository,
                userRepository,
                webSocketPublisher,
                notificationService,
                clock
        );

        sampleProduct = Product.builder()
                .id(10L)
                .sellerId(1L)
                .title("Vintage Watch")
                .status(ProductStatus.IN_AUCTION)
                .build();

        sampleAuction = Auction.builder()
                .id(100L)
                .productId(10L)
                .sellerId(1L)
                .startPrice(BigDecimal.valueOf(100))
                .bidIncrement(BigDecimal.valueOf(10))
                .currentPrice(BigDecimal.valueOf(100))
                .highestBidderId(null)
                .bidCount(0)
                .startTime(NOW.minus(1, ChronoUnit.HOURS))
                .endTime(NOW.plus(2, ChronoUnit.HOURS))
                .status(AuctionStatus.ACTIVE)
                .build();
    }

    @Test
    @DisplayName("Đặt giá đầu tiên thành công: kiểm tra email đã xác minh (không khóa users), phát AuctionEvent BID_PLACED")
    void placeBid_FirstBid_Success() {
        BidRequest request = new BidRequest(BigDecimal.valueOf(100));
        Bid savedBid = Bid.builder()
                .id(50L)
                .auctionId(100L)
                .bidderId(2L)
                .amount(BigDecimal.valueOf(100))
                .createdAt(NOW)
                .build();
        User verifiedBidder = User.builder().id(2L).emailVerifiedAt(NOW.minus(1, ChronoUnit.DAYS)).build();

        when(userRepository.findById(2L)).thenReturn(Optional.of(verifiedBidder));
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));
        when(bidRepository.save(any(Bid.class))).thenReturn(savedBid);

        PlaceBidResponse response = bidService.placeBid(100L, 2L, "Nguyen Van Anh", request);

        assertNotNull(response);
        assertEquals(50L, response.bidId());
        assertEquals(100L, response.auctionId());
        assertEquals(BigDecimal.valueOf(100), response.amount());
        assertEquals(BigDecimal.valueOf(100), response.currentPrice());
        assertEquals(1, response.bidCount());
        assertEquals(BigDecimal.valueOf(110), response.minNextBid());

        verify(userRepository).findById(2L);
        verifyNoMoreInteractions(userRepository);
        verify(notificationService, never()).notify(any(), any(), any(), any(), any(), any());

        ArgumentCaptor<AuctionEvent> eventCaptor = ArgumentCaptor.forClass(AuctionEvent.class);
        verify(webSocketPublisher).publishAuctionEvent(eventCaptor.capture());
        AuctionEvent event = eventCaptor.getValue();
        assertEquals(AuctionEventType.BID_PLACED, event.type());
        assertEquals("N***h", event.highestBidderName());
        assertNotNull(event.bid());
        assertEquals(50L, event.bid().id());
        assertEquals("N***h", event.bid().bidderName());
    }

    @Test
    @DisplayName("Người bán tự đặt giá bị 409 SELF_BID_NOT_ALLOWED")
    void placeBid_SellerCannotBid_ThrowsConflict() {
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.placeBid(100L, 1L, "Seller", new BidRequest(BigDecimal.valueOf(120))));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals(ErrorCode.SELF_BID_NOT_ALLOWED, ex.getCode());
    }

    @Test
    @DisplayName("Đang dẫn đầu đặt tiếp bị 409 ALREADY_LEADING")
    void placeBid_AlreadyLeading_ThrowsConflict() {
        sampleAuction.setHighestBidderId(2L);
        sampleAuction.setBidCount(1);
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.placeBid(100L, 2L, "Bidder", new BidRequest(BigDecimal.valueOf(120))));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals(ErrorCode.ALREADY_LEADING, ex.getCode());
    }

    @Test
    @DisplayName("Đặt giá thấp hơn minNextBid bị 409 BID_TOO_LOW kèm details.minNextBid")
    void placeBid_AmountBelowIncrement_ThrowsBidTooLow() {
        sampleAuction.setBidCount(1);
        sampleAuction.setCurrentPrice(BigDecimal.valueOf(100));
        sampleAuction.setHighestBidderId(3L);
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.placeBid(100L, 2L, "Bidder", new BidRequest(BigDecimal.valueOf(105))));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals(ErrorCode.BID_TOO_LOW, ex.getCode());
        assertEquals(BigDecimal.valueOf(110), ex.getDetails().get("minNextBid"));
    }

    @Test
    @DisplayName("Đặt giá trên phiên của sản phẩm HIDDEN bị 404 NOT_FOUND")
    void placeBid_HiddenProduct_ThrowsNotFound() {
        sampleProduct.setStatus(ProductStatus.HIDDEN);
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.placeBid(100L, 2L, "Bidder", new BidRequest(BigDecimal.valueOf(100))));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        assertEquals(ErrorCode.NOT_FOUND, ex.getCode());
    }

    @Test
    @DisplayName("Đặt giá vượt người dẫn đầu gửi OUTBID cho leader cũ")
    void placeBid_OutbidsPreviousLeader_SendsOutbidNotification() {
        sampleAuction.setBidCount(1);
        sampleAuction.setCurrentPrice(BigDecimal.valueOf(100));
        sampleAuction.setHighestBidderId(3L);

        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));
        when(bidRepository.save(any(Bid.class))).thenAnswer(inv -> {
            Bid b = inv.getArgument(0);
            b.setId(55L);
            b.setCreatedAt(NOW);
            return b;
        });

        PlaceBidResponse response = bidService.placeBid(100L, 2L, "Bidder", new BidRequest(BigDecimal.valueOf(120)));

        assertEquals(55L, response.bidId());
        assertEquals(2, response.bidCount());
        assertEquals(BigDecimal.valueOf(130), response.minNextBid());
        verify(notificationService).notify(
                eq(3L),
                eq(NotificationType.OUTBID),
                any(),
                any(),
                eq("AUCTION"),
                eq(100L)
        );
    }

    @Test
    @DisplayName("Tranh chấp UNIQUE ở DB: DataIntegrityViolationException -> 409 CONFLICT")
    void placeBid_DuplicateAmountRaceCondition_ThrowsConflict() {
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));
        when(bidRepository.save(any(Bid.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for key 'uq_bids_auction_amount'"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.placeBid(100L, 2L, "Bidder", new BidRequest(BigDecimal.valueOf(100))));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals(ErrorCode.CONFLICT, ex.getCode());
    }

    // ---------------------------------------------------------------- getBidsByAuction

    @Test
    @DisplayName("Lịch sử đặt giá: che tên người đặt, người đặt không còn tồn tại hiển thị ***")
    void getBidsByAuction_Success_MasksBidderNames() {
        Pageable pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "amount"));
        Bid bid1 = Bid.builder().id(51L).auctionId(100L).bidderId(2L)
                .amount(BigDecimal.valueOf(120)).createdAt(NOW).build();
        Bid bid2 = Bid.builder().id(50L).auctionId(100L).bidderId(9L)
                .amount(BigDecimal.valueOf(100)).createdAt(NOW.minus(5, ChronoUnit.MINUTES)).build();
        User bidder = User.builder().id(2L).fullName("Nguyen Van Anh").build();

        when(auctionRepository.findById(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));
        when(bidRepository.findByAuctionId(eq(100L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(bid1, bid2), pageable, 2));
        when(userRepository.findAllById(any())).thenReturn(List.of(bidder));

        PageResponse<BidHistoryItem> response = bidService.getBidsByAuction(100L, new CurrentUser(3L, false), pageable);

        assertEquals(2, response.getContent().size());
        assertEquals(2, response.getTotalElements());
        assertEquals(1, response.getTotalPages());
        BidHistoryItem first = response.getContent().get(0);
        assertEquals(51L, first.id());
        assertEquals(BigDecimal.valueOf(120), first.amount());
        assertEquals("N***h", first.bidderName());
        assertEquals("***", response.getContent().get(1).bidderName());
    }

    @Test
    @DisplayName("Lịch sử đặt giá trống: trả trang rỗng, không truy vấn users")
    void getBidsByAuction_NoBids_ReturnsEmptyPage() {
        Pageable pageable = PageRequest.of(0, 20);
        when(auctionRepository.findById(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));
        when(bidRepository.findByAuctionId(eq(100L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));

        PageResponse<BidHistoryItem> response = bidService.getBidsByAuction(100L, null, pageable);

        assertTrue(response.getContent().isEmpty());
        assertEquals(0, response.getTotalElements());
        verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("Lịch sử đặt giá của phiên không tồn tại bị 404 NOT_FOUND")
    void getBidsByAuction_AuctionNotFound_ThrowsNotFound() {
        when(auctionRepository.findById(999L)).thenReturn(Optional.empty());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.getBidsByAuction(999L, null, PageRequest.of(0, 20)));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        assertEquals(ErrorCode.NOT_FOUND, ex.getCode());
        verifyNoInteractions(bidRepository);
    }

    @Test
    @DisplayName("Người dùng thường xem lịch sử phiên của sản phẩm HIDDEN bị 404 NOT_FOUND")
    void getBidsByAuction_HiddenProductForUser_ThrowsNotFound() {
        sampleProduct.setStatus(ProductStatus.HIDDEN);
        when(auctionRepository.findById(100L)).thenReturn(Optional.of(sampleAuction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(sampleProduct));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.getBidsByAuction(100L, new CurrentUser(3L, false), PageRequest.of(0, 20)));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        assertEquals(ErrorCode.NOT_FOUND, ex.getCode());
        verifyNoInteractions(bidRepository);
    }

    @Test
    @DisplayName("Admin xem được lịch sử phiên của sản phẩm HIDDEN, không cần kiểm tra sản phẩm")
    void getBidsByAuction_AdminSeesHiddenProduct() {
        Pageable pageable = PageRequest.of(0, 20);
        when(auctionRepository.findById(100L)).thenReturn(Optional.of(sampleAuction));
        when(bidRepository.findByAuctionId(eq(100L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));

        PageResponse<BidHistoryItem> response = bidService.getBidsByAuction(100L, new CurrentUser(99L, true), pageable);

        assertTrue(response.getContent().isEmpty());
        verifyNoInteractions(productRepository);
    }

    @Test
    @DisplayName("Sắp xếp theo trường ngoài danh sách cho phép bị 400 VALIDATION_ERROR")
    void getBidsByAuction_InvalidSort_ThrowsValidationError() {
        Pageable pageable = PageRequest.of(0, 20, Sort.by("bidderId"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.getBidsByAuction(100L, null, pageable));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals(ErrorCode.VALIDATION_ERROR, ex.getCode());
        verifyNoInteractions(auctionRepository, bidRepository);
    }

    // ---------------------------------------------------------------- getMyBids

    @Test
    @DisplayName("Lượt đặt của tôi lọc theo phiên, không có kết quả: trả trang rỗng, không truy vấn thêm")
    void getMyBids_FilterByAuction_NoBids_ReturnsEmptyPage() {
        Pageable pageable = PageRequest.of(0, 20);
        when(bidRepository.findByBidderIdAndAuctionId(eq(2L), eq(100L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));

        PageResponse<MyBidItem> response = bidService.getMyBids(2L, 100L, pageable);

        assertTrue(response.getContent().isEmpty());
        verify(bidRepository, never()).findByBidderId(eq(2L), any(Pageable.class));
        verifyNoInteractions(auctionRepository, productRepository, productImageRepository, orderRepository);
    }

    @Test
    @DisplayName("Lượt đặt của tôi: ghép phiên, sản phẩm, ảnh chính, trạng thái dẫn đầu và đơn hàng của phiên đã thắng")
    void getMyBids_Success_BuildsItemsWithAuctionProductImageAndOrder() {
        Pageable pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));

        // Phiên 100 đã kết thúc và người dùng 2 thắng
        Auction wonAuction = Auction.builder()
                .id(100L).productId(10L).sellerId(1L)
                .currentPrice(BigDecimal.valueOf(150)).highestBidderId(2L).winnerId(2L)
                .endTime(NOW.minus(1, ChronoUnit.HOURS)).status(AuctionStatus.ENDED)
                .build();
        // Phiên 200 đang diễn ra, người dùng 2 đã bị vượt giá
        Auction activeAuction = Auction.builder()
                .id(200L).productId(20L).sellerId(1L)
                .currentPrice(BigDecimal.valueOf(300)).highestBidderId(3L)
                .endTime(NOW.plus(1, ChronoUnit.HOURS)).status(AuctionStatus.ACTIVE)
                .build();
        Product otherProduct = Product.builder().id(20L).sellerId(1L).title("Film Camera")
                .status(ProductStatus.IN_AUCTION).build();

        Bid bidWon = Bid.builder().id(61L).auctionId(100L).bidderId(2L)
                .amount(BigDecimal.valueOf(150)).createdAt(NOW.minus(2, ChronoUnit.HOURS)).build();
        Bid bidOutbid = Bid.builder().id(62L).auctionId(200L).bidderId(2L)
                .amount(BigDecimal.valueOf(250)).createdAt(NOW.minus(30, ChronoUnit.MINUTES)).build();
        // Phiên 300 không còn trong cơ sở dữ liệu
        Bid bidOrphan = Bid.builder().id(63L).auctionId(300L).bidderId(2L)
                .amount(BigDecimal.valueOf(80)).createdAt(NOW.minus(3, ChronoUnit.HOURS)).build();

        ProductImage watchExtra = ProductImage.builder().id(1L).productId(10L)
                .imageUrl("https://img/watch-2.jpg").isPrimary(false).build();
        ProductImage watchPrimary = ProductImage.builder().id(2L).productId(10L)
                .imageUrl("https://img/watch-1.jpg").isPrimary(true).build();
        ProductImage cameraFirst = ProductImage.builder().id(3L).productId(20L)
                .imageUrl("https://img/camera-1.jpg").isPrimary(false).build();

        Order order = Order.builder().id(700L).auctionId(100L).build();

        when(bidRepository.findByBidderId(eq(2L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(bidWon, bidOutbid, bidOrphan), pageable, 3));
        when(auctionRepository.findAllById(any())).thenReturn(List.of(wonAuction, activeAuction));
        when(productRepository.findAllById(any())).thenReturn(List.of(sampleProduct, otherProduct));
        when(productImageRepository.findByProductIdInOrderByIdAsc(any()))
                .thenReturn(List.of(watchExtra, watchPrimary, cameraFirst));
        when(orderRepository.findByAuctionIdIn(List.of(100L))).thenReturn(List.of(order));

        PageResponse<MyBidItem> response = bidService.getMyBids(2L, null, pageable);

        assertEquals(3, response.getContent().size());
        assertEquals(3, response.getTotalElements());

        MyBidItem won = response.getContent().get(0);
        assertEquals(61L, won.id());
        assertEquals("Vintage Watch", won.title());
        assertEquals("https://img/watch-1.jpg", won.primaryImageUrl());
        assertEquals(AuctionStatus.ENDED, won.auctionStatus());
        assertEquals(BigDecimal.valueOf(150), won.currentPrice());
        assertTrue(won.leading());
        assertEquals(700L, won.orderId());

        MyBidItem outbid = response.getContent().get(1);
        assertEquals("Film Camera", outbid.title());
        assertEquals("https://img/camera-1.jpg", outbid.primaryImageUrl());
        assertEquals(AuctionStatus.ACTIVE, outbid.auctionStatus());
        assertFalse(outbid.leading());
        assertNull(outbid.orderId());

        MyBidItem orphan = response.getContent().get(2);
        assertEquals(300L, orphan.auctionId());
        assertNull(orphan.title());
        assertNull(orphan.primaryImageUrl());
        assertNull(orphan.auctionStatus());
        assertNull(orphan.currentPrice());
        assertFalse(orphan.leading());
        assertNull(orphan.orderId());
    }

    @Test
    @DisplayName("Lượt đặt của tôi trên phiên đã kết thúc mà không thắng: không truy vấn đơn hàng")
    void getMyBids_EndedAuctionNotWon_DoesNotQueryOrders() {
        Pageable pageable = PageRequest.of(0, 20);
        Auction lostAuction = Auction.builder()
                .id(100L).productId(10L).sellerId(1L)
                .currentPrice(BigDecimal.valueOf(200)).highestBidderId(3L).winnerId(3L)
                .endTime(NOW.minus(1, ChronoUnit.HOURS)).status(AuctionStatus.ENDED)
                .build();
        Bid bid = Bid.builder().id(61L).auctionId(100L).bidderId(2L)
                .amount(BigDecimal.valueOf(150)).createdAt(NOW.minus(2, ChronoUnit.HOURS)).build();

        when(bidRepository.findByBidderIdAndAuctionId(eq(2L), eq(100L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(bid), pageable, 1));
        when(auctionRepository.findAllById(any())).thenReturn(List.of(lostAuction));
        when(productRepository.findAllById(any())).thenReturn(List.of(sampleProduct));
        when(productImageRepository.findByProductIdInOrderByIdAsc(any())).thenReturn(List.of());

        PageResponse<MyBidItem> response = bidService.getMyBids(2L, 100L, pageable);

        MyBidItem item = response.getContent().get(0);
        assertEquals("Vintage Watch", item.title());
        assertNull(item.primaryImageUrl());
        assertFalse(item.leading());
        assertNull(item.orderId());
        verifyNoInteractions(orderRepository);
    }

    @Test
    @DisplayName("placeBid: người đặt chưa xác minh email -> 403 EMAIL_NOT_VERIFIED, không khóa phiên")
    void placeBid_UnverifiedEmail_ThrowsEmailNotVerified() {
        User unverifiedBidder = User.builder().id(2L).emailVerifiedAt(null).build();
        when(userRepository.findById(2L)).thenReturn(Optional.of(unverifiedBidder));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> bidService.placeBid(100L, 2L, "Bidder Two", new BidRequest(BigDecimal.valueOf(110))));

        assertEquals(ErrorCode.EMAIL_NOT_VERIFIED, ex.getCode());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        verifyNoInteractions(auctionRepository);
    }
}
