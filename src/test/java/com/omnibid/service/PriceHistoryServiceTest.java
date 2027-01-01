package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auction.PriceHistoryPoint;
import com.omnibid.dto.auction.PriceHistoryResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.impl.PriceHistoryServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PriceHistoryServiceTest {

    private static final Instant START = Instant.parse("2026-07-01T08:00:00Z");

    @Mock private AuctionRepository auctionRepository;
    @Mock private ProductRepository productRepository;
    @Mock private BidRepository bidRepository;
    @Mock private UserRepository userRepository;

    private PriceHistoryServiceImpl priceHistoryService;

    @BeforeEach
    void setUp() {
        priceHistoryService = new PriceHistoryServiceImpl(
                auctionRepository, productRepository, bidRepository, userRepository, new AppProperties()
        );
    }

    @Test
    @DisplayName("getPriceHistory: 0 bid chỉ trả mốc gốc seq=0 với delta=0, maskedBidder=null")
    void zeroBids_ReturnsOnlyOriginPoint() {
        Auction auction = Auction.builder()
                .id(1L).productId(10L).startPrice(BigDecimal.valueOf(1_000_000))
                .currentPrice(BigDecimal.valueOf(1_000_000)).startTime(START).endTime(START.plusSeconds(3600))
                .build();
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(Product.builder().id(10L).status(ProductStatus.IN_AUCTION).build()));
        when(bidRepository.findByAuctionIdOrderByCreatedAtAscIdAsc(1L)).thenReturn(List.of());

        PriceHistoryResponse res = priceHistoryService.getPriceHistory(1L, null);

        assertThat(res.totalBidCount()).isZero();
        assertThat(res.sampled()).isFalse();
        assertThat(res.points()).hasSize(1);
        PriceHistoryPoint origin = res.points().get(0);
        assertThat(origin.seq()).isZero();
        assertThat(origin.amount()).isEqualByComparingTo("1000000");
        assertThat(origin.delta()).isEqualByComparingTo("0");
        assertThat(origin.isAuto()).isFalse();
        assertThat(origin.maskedBidder()).isNull();
    }

    @Test
    @DisplayName("getPriceHistory: tính đúng delta, isAuto, che tên bidder và chặn product HIDDEN với user thường")
    void normalBids_ComputesDeltaMasksBidderAndBlocksHidden() {
        Auction auction = Auction.builder()
                .id(2L).productId(20L).startPrice(BigDecimal.valueOf(1_000_000))
                .currentPrice(BigDecimal.valueOf(1_250_000)).startTime(START)
                .originalEndTime(START.plusSeconds(3600)).endTime(START.plusSeconds(3720)).extensionCount(1)
                .build();
        when(auctionRepository.findById(2L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(20L)).thenReturn(Optional.of(Product.builder().id(20L).status(ProductStatus.IN_AUCTION).build()));
        when(bidRepository.findByAuctionIdOrderByCreatedAtAscIdAsc(2L)).thenReturn(List.of(
                Bid.builder().id(1L).auctionId(2L).bidderId(100L).amount(BigDecimal.valueOf(1_100_000))
                        .isAuto(false).createdAt(START.plusSeconds(60)).build(),
                Bid.builder().id(2L).auctionId(2L).bidderId(200L).amount(BigDecimal.valueOf(1_250_000))
                        .isAuto(true).createdAt(START.plusSeconds(120)).build()
        ));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(100L).fullName("Nguyễn Văn A").build(),
                User.builder().id(200L).fullName("Trần Thị B").build()
        ));

        PriceHistoryResponse res = priceHistoryService.getPriceHistory(2L, null);

        assertThat(res.sampled()).isFalse();
        assertThat(res.extensionCount()).isEqualTo(1);
        assertThat(res.points()).hasSize(3);
        assertThat(res.points().get(1).delta()).isEqualByComparingTo("100000");
        assertThat(res.points().get(1).isAuto()).isFalse();
        assertThat(res.points().get(1).maskedBidder()).isEqualTo("N***A");
        assertThat(res.points().get(2).delta()).isEqualByComparingTo("150000");
        assertThat(res.points().get(2).isAuto()).isTrue();
        assertThat(res.points().get(2).maskedBidder()).isEqualTo("T***B");

        // Hidden product -> 404 for anonymous/non-admin, allowed for admin
        when(productRepository.findById(20L)).thenReturn(Optional.of(Product.builder().id(20L).status(ProductStatus.HIDDEN).build()));
        assertThatThrownBy(() -> priceHistoryService.getPriceHistory(2L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(priceHistoryService.getPriceHistory(2L, new CurrentUser(99L, true)).points()).hasSize(3);
    }

    @Test
    @DisplayName("getPriceHistory: >200 bids bật sampled=true, giữ mốc 0, bid đầu, bid cuối, bước nhảy lớn nhất theo thứ tự tăng")
    void overMaxPoints_DownsamplesKeepingKeyJumpsAndOrder() {
        int total = 260;
        List<Bid> bids = new ArrayList<>(total);
        BigDecimal price = BigDecimal.valueOf(1_000_000);
        for (int i = 1; i <= total; i++) {
            BigDecimal step = (i == 130) ? BigDecimal.valueOf(5_000_000) : BigDecimal.valueOf(10_000);
            price = price.add(step);
            bids.add(Bid.builder()
                    .id((long) i).auctionId(3L).bidderId(100L)
                    .amount(price).isAuto(i % 2 == 0).createdAt(START.plusSeconds(i * 10L))
                    .build());
        }
        Auction auction = Auction.builder()
                .id(3L).productId(30L).startPrice(BigDecimal.valueOf(1_000_000))
                .currentPrice(price).startTime(START).endTime(START.plusSeconds(10000))
                .build();
        when(auctionRepository.findById(3L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(30L)).thenReturn(Optional.of(Product.builder().id(30L).status(ProductStatus.IN_AUCTION).build()));
        when(bidRepository.findByAuctionIdOrderByCreatedAtAscIdAsc(3L)).thenReturn(bids);
        when(userRepository.findAllById(any())).thenReturn(List.of(User.builder().id(100L).fullName("Bidder").build()));

        PriceHistoryResponse res = priceHistoryService.getPriceHistory(3L, null);

        assertThat(res.sampled()).isTrue();
        assertThat(res.totalBidCount()).isEqualTo(260);
        assertThat(res.points()).hasSize(201); // origin + 200 sampled bids
        assertThat(res.points().get(0).seq()).isEqualTo(0);
        assertThat(res.points().get(1).seq()).isEqualTo(1);
        assertThat(res.points().get(res.points().size() - 1).seq()).isEqualTo(260);
        assertThat(res.points()).anyMatch(p -> p.seq() == 130 && p.delta().compareTo(BigDecimal.valueOf(5_000_000)) == 0);

        // Strictly increasing sequence order
        for (int i = 1; i < res.points().size(); i++) {
            assertThat(res.points().get(i).seq()).isGreaterThan(res.points().get(i - 1).seq());
        }
    }
}
