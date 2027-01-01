package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.ImageValidator;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.review.ReviewSummaryPageResponse;
import com.omnibid.dto.shop.ShopResponse;
import com.omnibid.dto.shop.UpdateShopRequest;
import com.omnibid.entity.Review;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.ReviewRole;
import com.omnibid.enums.SellerTier;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.mapper.AuctionMapper;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.service.impl.ShopServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReputationAndShopServiceTest {

    @Mock private ShopRepository shopRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private ReviewRepository reviewRepository;
    @Mock private AuctionMapper auctionMapper;
    @Mock private ImageValidator imageValidator;
    @Mock private ImageStorageService imageStorageService;
    @Mock private AfterCommitExecutor afterCommitExecutor;
    @Mock private TransactionTemplate transactionTemplate;

    private AppProperties appProperties;
    private ShopServiceImpl shopService;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        shopService = new ShopServiceImpl(
                shopRepository,
                userRepository,
                auctionRepository,
                reviewRepository,
                auctionMapper,
                imageValidator,
                imageStorageService,
                afterCommitExecutor,
                transactionTemplate,
                appProperties
        );
    }

    @Test
    @DisplayName("ReputationCalculator: Bayesian weighted score edge cases & HALF_UP rounding")
    void bayesianWeightedScore() {
        assertThat(ReputationCalculator.computeWeightedScore(new BigDecimal("5.00"), 0, 5, 4.0))
                .isEqualByComparingTo("0.000");
        assertThat(ReputationCalculator.computeWeightedScore(new BigDecimal("5.00"), 5, 5, 4.0))
                .isEqualByComparingTo("4.500");
        assertThat(ReputationCalculator.computeWeightedScore(new BigDecimal("4.85"), 20, 5, 4.0))
                .isEqualByComparingTo("4.680");
        assertThat(ReputationCalculator.computeWeightedScore(new BigDecimal("4.33"), 3, 5, 4.0))
                .isEqualByComparingTo("4.124");
    }

    @Test
    @DisplayName("ReputationCalculator: ranh giới SellerTier (NEW / TRUSTED / TOP_RATED) và tác động warningCount")
    void sellerTierBoundaries() {
        assertThat(ReputationCalculator.resolveSellerTier(20, 10, new BigDecimal("4.700"), 0))
                .isEqualTo(SellerTier.TOP_RATED);
        assertThat(ReputationCalculator.resolveSellerTier(20, 10, new BigDecimal("4.700"), 1))
                .isEqualTo(SellerTier.TRUSTED);
        assertThat(ReputationCalculator.resolveSellerTier(5, 3, new BigDecimal("4.200"), 1))
                .isEqualTo(SellerTier.TRUSTED);
        assertThat(ReputationCalculator.resolveSellerTier(5, 3, new BigDecimal("4.200"), 2))
                .isEqualTo(SellerTier.NEW);
        assertThat(ReputationCalculator.resolveSellerTier(4, 3, new BigDecimal("4.900"), 0))
                .isEqualTo(SellerTier.NEW);
        assertThat(ReputationCalculator.resolveSellerTier(5, 2, new BigDecimal("4.900"), 0))
                .isEqualTo(SellerTier.NEW);
    }

    @Test
    @DisplayName("ensureShopExistsForUser: tự tạo shop mặc định với slug shop-{ownerId} khi chưa tồn tại")
    void ensureShopExistsForUser_CreatesDefault() {
        User owner = User.builder()
                .id(42L)
                .fullName("Nguyễn Văn Bán")
                .email("seller@omnibid.local")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .build();
        when(shopRepository.findByOwnerId(42L)).thenReturn(Optional.empty());
        when(userRepository.findById(42L)).thenReturn(Optional.of(owner));
        when(shopRepository.existsBySlug("shop-42")).thenReturn(false);
        when(shopRepository.saveAndFlush(any(Shop.class))).thenAnswer(inv -> {
            Shop s = inv.getArgument(0);
            s.setId(9L);
            return s;
        });

        Shop created = shopService.ensureShopExistsForUser(42L);

        assertThat(created.getOwnerId()).isEqualTo(42L);
        assertThat(created.getShopName()).isEqualTo("Nguyễn Văn Bán");
        assertThat(created.getSlug()).isEqualTo("shop-42");
        assertThat(created.isActive()).isTrue();
    }

    @Test
    @DisplayName("updateMyShop: từ chối khi slug đã thuộc gian hàng khác")
    void updateMyShop_DuplicateSlug_ThrowsConflict() {
        Shop existing = Shop.builder().id(10L).ownerId(42L).shopName("Old").slug("shop-42").isActive(true).build();
        when(shopRepository.findByOwnerId(42L)).thenReturn(Optional.of(existing));
        when(shopRepository.existsBySlugAndIdNot("taken-slug", 10L)).thenReturn(true);

        UpdateShopRequest req = new UpdateShopRequest("New Shop", "taken-slug", "Desc");

        assertThatThrownBy(() -> shopService.updateMyShop(42L, req))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.SHOP_SLUG_ALREADY_EXISTS);
    }

    @Test
    @DisplayName("getPublicShop: trả 404 khi shop bị vô hiệu hóa hoặc chủ shop bị BANNED")
    void getPublicShop_InactiveOrBanned_ThrowsNotFound() {
        Shop inactiveShop = Shop.builder().id(5L).ownerId(50L).slug("hidden-shop").isActive(false).build();
        when(shopRepository.findBySlug("hidden-shop")).thenReturn(Optional.of(inactiveShop));

        assertThatThrownBy(() -> shopService.getPublicShop("hidden-shop"))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);

        Shop activeShop = Shop.builder().id(6L).ownerId(51L).slug("banned-shop").isActive(true).build();
        User bannedOwner = User.builder().id(51L).fullName("Banned").status(UserStatus.BANNED).build();
        when(shopRepository.findBySlug("banned-shop")).thenReturn(Optional.of(activeShop));
        when(userRepository.findById(51L)).thenReturn(Optional.of(bannedOwner));

        assertThatThrownBy(() -> shopService.getPublicShop("banned-shop"))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("getPublicShop & getShopReviews: che tên người đánh giá, đủ breakdown 1..5 và tính đúng tier")
    void getPublicShopAndReviews_MasksReviewerAndComputesTier() {
        Shop shop = Shop.builder()
                .id(7L)
                .ownerId(70L)
                .shopName("Đồng Hồ Cổ")
                .slug("dong-ho-co")
                .ratingAvg(new BigDecimal("4.90"))
                .ratingCount(12)
                .weightedScore(new BigDecimal("4.750"))
                .completedOrdersCount(25)
                .isActive(true)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z"))
                .build();
        User owner = User.builder()
                .id(70L)
                .fullName("Trần Chủ Shop")
                .email("secret@omnibid.local")
                .status(UserStatus.ACTIVE)
                .warningCount(0)
                .build();
        User reviewer = User.builder().id(80L).fullName("Lê Người Mua").status(UserStatus.ACTIVE).build();
        Review rev = Review.builder()
                .id(101L)
                .orderId(201L)
                .reviewerId(80L)
                .revieweeId(70L)
                .reviewRole(ReviewRole.BUYER_TO_SELLER)
                .rating(5)
                .comment("Rất uy tín")
                .isHidden(false)
                .createdAt(Instant.parse("2026-02-01T00:00:00Z"))
                .build();

        when(shopRepository.findBySlug("dong-ho-co")).thenReturn(Optional.of(shop));
        when(userRepository.findById(70L)).thenReturn(Optional.of(owner));
        when(auctionRepository.countActiveAuctionsBySellerIds(any()))
                .thenReturn(List.<Object[]>of(new Object[]{70L, 3L}));
        when(reviewRepository.findByRevieweeIdAndReviewRoleAndIsHiddenFalse(eq(70L), eq(ReviewRole.BUYER_TO_SELLER), any()))
                .thenReturn(new PageImpl<>(List.of(rev), PageRequest.of(0, 10), 1));
        when(reviewRepository.countRatingBreakdown(70L, ReviewRole.BUYER_TO_SELLER))
                .thenReturn(List.of(new Object[]{5, 10L}, new Object[]{4, 2L}));
        when(userRepository.findAllById(any())).thenReturn(List.of(reviewer));

        ShopResponse shopRes = shopService.getPublicShop("dong-ho-co");
        assertThat(shopRes.sellerTier()).isEqualTo(SellerTier.TOP_RATED);
        assertThat(shopRes.activeAuctionCount()).isEqualTo(3L);

        ReviewSummaryPageResponse revRes = shopService.getShopReviews("dong-ho-co", PageRequest.of(0, 10));
        assertThat(revRes.ratingBreakdown()).containsEntry(1, 0L).containsEntry(4, 2L).containsEntry(5, 10L);
        assertThat(revRes.reviews().getContent()).hasSize(1);
        assertThat(revRes.reviews().getContent().get(0).reviewerName()).isEqualTo("L***a");
    }

    @Test
    @DisplayName("recomputeSellerStats: tính Bayesian score và gọi updateRatingStats trên shops")
    void recomputeSellerStats_UpdatesShop() {
        Shop shop = Shop.builder().id(8L).ownerId(70L).slug("shop-70").isActive(true).build();
        when(shopRepository.findByOwnerId(70L)).thenReturn(Optional.of(shop));
        when(reviewRepository.aggregateRatingStats(70L, ReviewRole.BUYER_TO_SELLER))
                .thenReturn(List.<Object[]>of(new Object[]{5L, 5.0}));

        shopService.recomputeSellerStats(70L);

        ArgumentCaptor<BigDecimal> avgCap = ArgumentCaptor.forClass(BigDecimal.class);
        ArgumentCaptor<BigDecimal> weightedCap = ArgumentCaptor.forClass(BigDecimal.class);
        verify(shopRepository).updateRatingStats(eq(70L), avgCap.capture(), eq(5), weightedCap.capture());
        assertThat(avgCap.getValue()).isEqualByComparingTo("5.00");
        assertThat(weightedCap.getValue()).isEqualByComparingTo("4.500");
    }
}
