package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.admin.AdminDashboardResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ReportStatus;
import com.omnibid.enums.SellerTier;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.impl.AdminDashboardServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminDashboardServiceTest {

    // 2026-07-10T10:00:00Z = 2026-07-10 17:00 +07:00
    private static final Instant NOW = Instant.parse("2026-07-10T10:00:00Z");

    @Mock private UserRepository userRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private BidRepository bidRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ProductRepository productRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private ReportRepository reportRepository;
    @Mock private ShopRepository shopRepository;
    @Mock private ReviewRepository reviewRepository;

    private AdminDashboardServiceImpl service;
    private final CurrentUser admin = new CurrentUser(99L, true);

    @BeforeEach
    void setUp() {
        service = new AdminDashboardServiceImpl(
                userRepository, auctionRepository, bidRepository, orderRepository,
                productRepository, categoryRepository, reportRepository, shopRepository,
                reviewRepository, new AppProperties(), Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("getDashboard: gom nhóm ngày chuẩn Asia/Ho_Chi_Minh, lấp 0 ngày trống, tính tỷ lệ & top")
    void getDashboard_GroupsByHoChiMinhFillsZeroAndComputesRates() {
        LocalDate from = LocalDate.of(2026, 7, 8);
        LocalDate to = LocalDate.of(2026, 7, 10);

        // 2026-07-08T18:30:00Z is 2026-07-09 01:30 +07:00 -> must land on 2026-07-09!
        Instant lateUtcNextVnDay = Instant.parse("2026-07-08T18:30:00Z");
        when(userRepository.findCreatedAtInRange(any(), any())).thenReturn(List.of(lateUtcNextVnDay));

        Auction endedAuc = Auction.builder()
                .id(1L).productId(10L).status(AuctionStatus.ENDED).createdAt(lateUtcNextVnDay).build();
        Auction unsoldAuc = Auction.builder()
                .id(2L).productId(10L).status(AuctionStatus.UNSOLD).createdAt(lateUtcNextVnDay).build();
        when(auctionRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(endedAuc, unsoldAuc));
        when(bidRepository.findCreatedAtInRange(any(), any())).thenReturn(List.of(lateUtcNextVnDay));

        Order completed = Order.builder()
                .id(100L).productId(10L).status(OrderStatus.COMPLETED)
                .finalPrice(BigDecimal.valueOf(2_000_000)).completedAt(lateUtcNextVnDay).createdAt(lateUtcNextVnDay).build();
        Order expired = Order.builder()
                .id(101L).productId(10L).status(OrderStatus.EXPIRED)
                .finalPrice(BigDecimal.valueOf(1_000_000)).createdAt(lateUtcNextVnDay).build();
        when(orderRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any()))
                .thenReturn(List.of(completed, expired));
        when(orderRepository.findCompletedInRange(any(), any())).thenReturn(List.of(completed));

        when(auctionRepository.countByStatus(AuctionStatus.ACTIVE)).thenReturn(5L);
        when(reportRepository.countByStatus(ReportStatus.PENDING)).thenReturn(3L);
        when(shopRepository.countByIsActiveFalse()).thenReturn(1L);
        when(reviewRepository.countByIsHiddenTrue()).thenReturn(2L);
        when(reviewRepository.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any())).thenReturn(4L);

        when(productRepository.findAllById(any())).thenReturn(List.of(Product.builder().id(10L).categoryId(7L).build()));
        when(categoryRepository.findAllById(any())).thenReturn(List.of(Category.builder().id(7L).name("Đồng hồ cổ").build()));
        when(shopRepository.findTopActiveShops(any())).thenReturn(List.of(
                Shop.builder().id(1L).ownerId(50L).shopName("Top Shop").slug("top-shop")
                        .ratingAvg(new BigDecimal("4.90")).ratingCount(12).weightedScore(new BigDecimal("4.750"))
                        .completedOrdersCount(25).isActive(true).build()
        ));
        when(userRepository.findAllById(any())).thenReturn(List.of(User.builder().id(50L).warningCount(0).build()));

        AdminDashboardResponse res = service.getDashboard(admin, from, to);

        assertThat(res.timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(res.dailySeries()).hasSize(3);
        assertThat(res.dailySeries().get(0).date()).isEqualTo(LocalDate.of(2026, 7, 8));
        assertThat(res.dailySeries().get(0).newUsers()).isZero();
        assertThat(res.dailySeries().get(1).date()).isEqualTo(LocalDate.of(2026, 7, 9));
        assertThat(res.dailySeries().get(1).newUsers()).isEqualTo(1L);
        assertThat(res.dailySeries().get(1).gmv()).isEqualByComparingTo("2000000");

        assertThat(res.summary().completedGmv()).isEqualByComparingTo("2000000");
        assertThat(res.summary().avgOrderValue()).isEqualByComparingTo("2000000");
        assertThat(res.summary().paymentSuccessRate()).isEqualTo(0.5);
        assertThat(res.summary().unsoldRate()).isEqualTo(0.5);
        assertThat(res.topCategories()).hasSize(1);
        assertThat(res.topCategories().get(0).categoryName()).isEqualTo("Đồng hồ cổ");
        assertThat(res.topShops()).hasSize(1);
        assertThat(res.topShops().get(0).sellerTier()).isEqualTo(SellerTier.TOP_RATED);
    }

    @Test
    @DisplayName("getDashboard: chia 0 an toàn và chặn from > to hoặc vượt max-range-days (180)")
    void getDashboard_SafeZeroDivisionAndDateValidation() {
        when(userRepository.findCreatedAtInRange(any(), any())).thenReturn(List.of());
        when(auctionRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any())).thenReturn(List.of());
        when(bidRepository.findCreatedAtInRange(any(), any())).thenReturn(List.of());
        when(orderRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any())).thenReturn(List.of());
        when(orderRepository.findCompletedInRange(any(), any())).thenReturn(List.of());
        when(shopRepository.findTopActiveShops(any())).thenReturn(List.of());

        AdminDashboardResponse empty = service.getDashboard(admin, LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 10));
        assertThat(empty.summary().paymentSuccessRate()).isZero();
        assertThat(empty.summary().unsoldRate()).isZero();
        assertThat(empty.summary().avgOrderValue()).isEqualByComparingTo("0");

        assertThatThrownBy(() -> service.getDashboard(admin, LocalDate.of(2026, 7, 11), LocalDate.of(2026, 7, 10)))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThatThrownBy(() -> service.getDashboard(admin, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 7, 10)))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
