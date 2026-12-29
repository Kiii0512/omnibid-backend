package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.auction.RecommendedAuctionItemResponse;
import com.omnibid.dto.auction.RecommendedAuctionResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.UserAuctionView;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ProductCondition;
import com.omnibid.enums.ProductStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserAuctionViewRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.impl.RecommendationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecommendationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private ProductImageRepository productImageRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private UserAuctionViewRepository userAuctionViewRepository;
    @Mock
    private BidRepository bidRepository;

    private RecommendationServiceImpl recommendationService;

    @BeforeEach
    void setUp() {
        recommendationService = new RecommendationServiceImpl(
                auctionRepository,
                productRepository,
                productImageRepository,
                categoryRepository,
                userAuctionViewRepository,
                bidRepository,
                clock
        );
    }

    @Test
    @DisplayName("recordView: phiên không tồn tại -> 404; khách ẩn danh hoặc chính seller -> không ghi DB")
    void recordView_NotFoundAnonymousAndSellerGuards() {
        when(auctionRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> recommendationService.recordView(999L, new CurrentUser(5L, false)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        Auction auction = activeAuction(1L, 10L, 2L, 1_000_000);
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(auction));

        recommendationService.recordView(1L, null);
        recommendationService.recordView(1L, new CurrentUser(2L, false));

        verify(userAuctionViewRepository, never()).save(any());
        verify(userAuctionViewRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("recordView: chống spam F5 trong 30 giây và tăng view_count sau > 30 giây")
    void recordView_DebounceWithin30SecondsAndIncrementAfter() {
        Auction auction = activeAuction(1L, 10L, 2L, 1_000_000);
        Product product = Product.builder().id(10L).categoryId(11L).title("iPhone").status(ProductStatus.IN_AUCTION).build();
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(auction));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));

        UserAuctionView recent = UserAuctionView.builder()
                .id(100L).userId(5L).auctionId(1L).categoryId(11L).viewCount(2)
                .lastViewedAt(NOW.minusSeconds(10)).build();
        when(userAuctionViewRepository.findByUserIdAndAuctionId(5L, 1L)).thenReturn(Optional.of(recent));

        recommendationService.recordView(1L, new CurrentUser(5L, false));
        assertThat(recent.getViewCount()).isEqualTo(2);
        assertThat(recent.getLastViewedAt()).isEqualTo(NOW);

        recent.setLastViewedAt(NOW.minusSeconds(45));
        recommendationService.recordView(1L, new CurrentUser(5L, false));
        assertThat(recent.getViewCount()).isEqualTo(3);

        ArgumentCaptor<UserAuctionView> captor = ArgumentCaptor.forClass(UserAuctionView.class);
        verify(userAuctionViewRepository, times(2)).save(captor.capture());
    }

    @Test
    @DisplayName("getRecommendedAuctions: cold start (khách ẩn danh) xáo trộn deterministic theo seed và trả mode=RANDOM")
    void getRecommendedAuctions_ColdStart_DeterministicWithSeed() {
        List<Auction> pool = List.of(
                activeAuction(1L, 101L, 2L, 1_000_000),
                activeAuction(2L, 102L, 2L, 2_000_000),
                activeAuction(3L, 103L, 3L, 3_000_000),
                activeAuction(4L, 104L, 3L, 4_000_000)
        );
        when(auctionRepository.findActiveRecommendationPool(eq(null), any(Pageable.class))).thenReturn(pool);
        when(productRepository.findAllById(any())).thenReturn(List.of(
                product(101L, 11L, "iPhone 15", null),
                product(102L, 12L, "MacBook Pro", null),
                product(103L, 21L, "Seiko Watch", null),
                product(104L, 31L, "Acoustic Guitar", null)
        ));
        when(categoryRepository.findAllById(any())).thenReturn(List.of(
                Category.builder().id(11L).name("Điện thoại").slug("dien-thoai").build(),
                Category.builder().id(12L).name("Laptop").slug("laptop").build(),
                Category.builder().id(21L).name("Đồng hồ").slug("dong-ho").build(),
                Category.builder().id(31L).name("Guitar").slug("guitar-piano").build()
        ));
        when(productImageRepository.findByProductIdInOrderByIdAsc(any())).thenReturn(List.of());

        RecommendedAuctionResponse first = recommendationService.getRecommendedAuctions(null, 4, 42L);
        RecommendedAuctionResponse second = recommendationService.getRecommendedAuctions(null, 4, 42L);

        assertThat(first.mode()).isEqualTo("RANDOM");
        assertThat(first.items()).hasSize(4);
        assertThat(first.items()).allSatisfy(item -> {
            assertThat(item.reasonCode()).isEqualTo("RANDOM_COLD_START");
            assertThat(item.reasonLabel()).isEqualTo("Gợi ý dành cho bạn");
        });
        assertThat(first.items().stream().map(RecommendedAuctionItemResponse::id).toList())
                .containsExactlyElementsOf(second.items().stream().map(RecommendedAuctionItemResponse::id).toList());
    }

    @Test
    @DisplayName("getRecommendedAuctions: personalized ưu tiên cùng con > cùng cha > từ khóa customCategoryName > tầm giá và có slot khám phá không trùng ID")
    void getRecommendedAuctions_Personalized_RanksByCategoryHierarchyKeywordsPriceAndExplore() {
        CurrentUser viewer = new CurrentUser(50L, false);

        Category techParent = Category.builder().id(10L).name("Công nghệ").slug("cong-nghe").build();
        Category phoneLeaf = Category.builder().id(11L).name("Điện thoại").slug("dien-thoai").parent(techParent).build();
        Category laptopLeaf = Category.builder().id(12L).name("Laptop").slug("laptop").parent(techParent).build();
        Category otherSys = Category.builder().id(7L).name("Khác").slug("khac").isSystem(true).build();
        Category sportsParent = Category.builder().id(80L).name("Thể thao").slug("the-thao-da-ngoai").build();
        Category fishingLeaf = Category.builder().id(81L).name("Câu cá").slug("cau-ca").parent(sportsParent).build();

        // History: user viewed & bid on a Phone auction (#90) priced 10,000,000 with keyword "iphone" and "titanium"
        Auction historyAuction = activeAuction(90L, 900L, 9L, 10_000_000);
        Product historyProd = product(900L, 11L, "iPhone 15 Titanium 256GB", null);

        // Candidates (none owned by viewer=50L)
        Auction sameLeaf = activeAuction(1L, 101L, 2L, 11_000_000);      // Phone + keyword + price -> highest
        Auction sameParent = activeAuction(2L, 102L, 2L, 12_000_000);    // Laptop (same parent Công nghệ) + price
        Auction keywordCustom = activeAuction(3L, 103L, 2L, 50_000_000); // Khác with customCategoryName "Phụ kiện Titanium" (keyword match, outside price)
        Auction priceOnly = activeAuction(4L, 104L, 2L, 9_500_000);      // Unrelated category, only price band matches
        Auction exploreUnrelated = activeAuction(5L, 105L, 2L, 500_000); // Completely unrelated -> explore slot

        when(auctionRepository.findActiveRecommendationPool(eq(50L), any(Pageable.class)))
                .thenReturn(List.of(sameLeaf, sameParent, keywordCustom, priceOnly, exploreUnrelated));
        when(userAuctionViewRepository.findByUserIdOrderByLastViewedAtDesc(eq(50L), any(Pageable.class)))
                .thenReturn(List.of(UserAuctionView.builder()
                        .userId(50L).auctionId(90L).categoryId(11L).viewCount(3).lastViewedAt(NOW.minus(1, ChronoUnit.DAYS))
                        .build()));
        when(bidRepository.findByBidderIdOrderByCreatedAtDesc(eq(50L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(Bid.builder()
                        .auctionId(90L).bidderId(50L).amount(BigDecimal.valueOf(10_000_000))
                        .createdAt(NOW.minus(2, ChronoUnit.HOURS)).build())));
        when(auctionRepository.findAllById(Set.of(90L))).thenReturn(List.of(historyAuction));

        when(productRepository.findAllById(any())).thenReturn(List.of(
                historyProd,
                product(101L, 11L, "iPhone 16 Titanium", null),
                product(102L, 12L, "ThinkPad X1 Carbon", null),
                product(103L, 7L, "Hộp trưng bày", "Phụ kiện Titanium"),
                product(104L, 81L, "Cần câu carbon", null),
                product(105L, 81L, "Mồi câu cá lóc", null)
        ));
        when(categoryRepository.findAllById(any())).thenAnswer(inv -> {
            Set<Long> reqIds = Set.copyOf((java.util.Collection<Long>) inv.getArgument(0));
            return List.of(techParent, phoneLeaf, laptopLeaf, otherSys, sportsParent, fishingLeaf).stream()
                    .filter(c -> reqIds.contains(c.getId()))
                    .toList();
        });
        when(productImageRepository.findByProductIdInOrderByIdAsc(any())).thenReturn(List.of());

        RecommendedAuctionResponse res = recommendationService.getRecommendedAuctions(viewer, 5, 7L);

        assertThat(res.mode()).isEqualTo("PERSONALIZED");
        assertThat(res.items()).hasSize(5);
        // No duplicate IDs
        assertThat(res.items().stream().map(RecommendedAuctionItemResponse::id).distinct().count()).isEqualTo(5);

        // Top 3 ranking: sameLeaf (#1) > sameParent (#2) > keywordCustom / priceOnly
        assertThat(res.items().get(0).id()).isEqualTo(1L);
        assertThat(res.items().get(0).reasonCode()).isEqualTo("SAME_CATEGORY");
        assertThat(res.items().get(0).reasonLabel()).contains("Điện thoại");

        assertThat(res.items().get(1).id()).isEqualTo(2L);
        assertThat(res.items().get(1).reasonCode()).isEqualTo("SIMILAR_GROUP");
        assertThat(res.items().get(1).reasonLabel()).contains("Công nghệ");

        assertThat(res.items().stream().map(RecommendedAuctionItemResponse::reasonCode).toList())
                .contains("KEYWORD_MATCH", "EXPLORE_RANDOM");
        assertThat(res.items().get(4).reasonCode()).isEqualTo("EXPLORE_RANDOM");
        assertThat(res.items().get(4).id()).isEqualTo(5L);
    }

    private Auction activeAuction(Long id, Long productId, Long sellerId, long price) {
        return Auction.builder()
                .id(id)
                .productId(productId)
                .sellerId(sellerId)
                .startPrice(BigDecimal.valueOf(price))
                .bidIncrement(BigDecimal.valueOf(50_000))
                .currentPrice(BigDecimal.valueOf(price))
                .bidCount(1)
                .status(AuctionStatus.ACTIVE)
                .startTime(NOW.minus(1, ChronoUnit.DAYS))
                .endTime(NOW.plus(1, ChronoUnit.DAYS))
                .createdAt(NOW.minus(1, ChronoUnit.DAYS))
                .build();
    }

    private Product product(Long id, Long categoryId, String title, String customCategoryName) {
        return Product.builder()
                .id(id)
                .sellerId(2L)
                .categoryId(categoryId)
                .title(title)
                .customCategoryName(customCategoryName)
                .description("Mô tả")
                .condition(ProductCondition.GOOD)
                .status(ProductStatus.IN_AUCTION)
                .build();
    }
}
