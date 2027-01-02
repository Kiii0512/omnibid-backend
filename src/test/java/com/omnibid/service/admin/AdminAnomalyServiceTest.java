package com.omnibid.service.admin;

import com.omnibid.dto.admin.AdminAnomaliesResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AnomalySeverity;
import com.omnibid.enums.AnomalyType;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.impl.AdminAnomalyServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAnomalyServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-12T10:00:00Z");

    @Mock private AuctionRepository auctionRepository;
    @Mock private BidRepository bidRepository;
    @Mock private ProductRepository productRepository;
    @Mock private UserRepository userRepository;

    private AdminAnomalyServiceImpl service;
    private final CurrentUser admin = new CurrentUser(99L, true);

    @BeforeEach
    void setUp() {
        service = new AdminAnomalyServiceImpl(
                auctionRepository, bidRepository, productRepository, userRepository, Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("detectAnomalies: phát hiện đủ 4 loại tín hiệu, xếp hạng HIGH trước MEDIUM, hỗ trợ lọc type & minSeverity")
    void detectAnomalies_DetectsAllFourSignalsAndFilters() {
        // Auction 1: RAPID_PRICE_SPIKE (12x -> HIGH) + HEAVY_EXTENSION (6 -> HIGH) + BIDDER_CONCENTRATION
        Auction spikeAndExt = Auction.builder()
                .id(1L).productId(10L).sellerId(100L).status(AuctionStatus.ACTIVE)
                .startPrice(BigDecimal.valueOf(100_000)).currentPrice(BigDecimal.valueOf(1_200_000))
                .bidIncrement(BigDecimal.valueOf(10_000)).bidCount(8).extensionCount(6)
                .endTime(NOW.plusSeconds(600)).build();

        // Auction 2: FREQUENT_CANCEL_OR_RELIST (product cancelled 2x -> MEDIUM)
        Auction frequentCancel = Auction.builder()
                .id(2L).productId(20L).sellerId(101L).status(AuctionStatus.ACTIVE)
                .startPrice(BigDecimal.valueOf(500_000)).currentPrice(BigDecimal.valueOf(600_000))
                .bidIncrement(BigDecimal.valueOf(50_000)).bidCount(1).extensionCount(0)
                .endTime(NOW.plusSeconds(1200)).build();

        // Auction 3: Clean normal auction (should NOT be flagged)
        Auction clean = Auction.builder()
                .id(3L).productId(30L).sellerId(102L).status(AuctionStatus.ACTIVE)
                .startPrice(BigDecimal.valueOf(500_000)).currentPrice(BigDecimal.valueOf(600_000))
                .bidIncrement(BigDecimal.valueOf(50_000)).bidCount(2).extensionCount(0)
                .endTime(NOW.plusSeconds(1800)).build();

        List<Bid> bidsA1 = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            bidsA1.add(Bid.builder()
                    .id((long) i + 1).auctionId(1L).bidderId(i % 2 == 0 ? 501L : 502L)
                    .amount(BigDecimal.valueOf(200_000L + i * 150_000L)).isAuto(false)
                    .createdAt(NOW.minusSeconds(100 - i * 10L)).build());
        }

        when(auctionRepository.findRecentForAnomalyScan(any())).thenReturn(List.of(spikeAndExt, frequentCancel, clean));
        when(bidRepository.findByAuctionIdInOrderByCreatedAtAscIdAsc(any())).thenReturn(bidsA1);
        when(auctionRepository.countCancelledByProductIds(any()))
                .thenReturn(List.<Object[]>of(new Object[]{20L, 2L}));
        when(auctionRepository.countRecentCancelledBySellerIds(any(), any())).thenReturn(List.of());
        when(productRepository.findAllById(any())).thenReturn(List.of(
                Product.builder().id(10L).title("Phiên tăng sốc").build(),
                Product.builder().id(20L).title("Phiên hủy nhiều").build(),
                Product.builder().id(30L).title("Phiên sạch").build()
        ));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(100L).fullName("Seller 1").build(),
                User.builder().id(101L).fullName("Seller 2").build()
        ));

        AdminAnomaliesResponse all = service.detectAnomalies(admin, null, null, 50);
        assertThat(all.totalFlagged()).isEqualTo(2);
        assertThat(all.highCount()).isEqualTo(1);
        assertThat(all.mediumCount()).isEqualTo(1);
        assertThat(all.items().get(0).auctionId()).isEqualTo(1L);
        assertThat(all.items().get(0).signals())
                .extracting(AdminAnomaliesResponse.AnomalySignal::type)
                .contains(AnomalyType.RAPID_PRICE_SPIKE, AnomalyType.HEAVY_EXTENSION, AnomalyType.BIDDER_CONCENTRATION);
        assertThat(all.items().get(1).auctionId()).isEqualTo(2L);
        assertThat(all.items().get(1).signals())
                .extracting(AdminAnomaliesResponse.AnomalySignal::type)
                .containsExactly(AnomalyType.FREQUENT_CANCEL_OR_RELIST);

        // Filter by minSeverity = HIGH
        AdminAnomaliesResponse highOnly = service.detectAnomalies(admin, null, AnomalySeverity.HIGH, 50);
        assertThat(highOnly.items()).hasSize(1);
        assertThat(highOnly.items().get(0).auctionId()).isEqualTo(1L);

        // Filter by type = FREQUENT_CANCEL_OR_RELIST
        AdminAnomaliesResponse byType = service.detectAnomalies(admin, AnomalyType.FREQUENT_CANCEL_OR_RELIST, null, 50);
        assertThat(byType.items()).hasSize(1);
        assertThat(byType.items().get(0).auctionId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("detectAnomalies: không có phiên nào trả về danh sách rỗng an toàn")
    void detectAnomalies_EmptyData_ReturnsEmptySafely() {
        when(auctionRepository.findRecentForAnomalyScan(any())).thenReturn(List.of());

        AdminAnomaliesResponse res = service.detectAnomalies(admin, null, null, 50);
        assertThat(res.totalFlagged()).isZero();
        assertThat(res.items()).isEmpty();
    }
}
