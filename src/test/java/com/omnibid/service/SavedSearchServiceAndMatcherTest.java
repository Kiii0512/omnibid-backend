package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.search.CreateSavedSearchRequest;
import com.omnibid.dto.search.SavedSearchResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.SavedSearch;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OptionalEmailType;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.SavedSearchRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.service.impl.SavedSearchServiceImpl;
import com.omnibid.test.DirectTransactionTemplate;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SavedSearchServiceAndMatcherTest {

    private static final Instant NOW = Instant.parse("2026-07-02T09:00:00Z");

    @Mock private SavedSearchRepository savedSearchRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private ProductRepository productRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private EmailPreferenceService emailPreferenceService;
    @Mock private OptionalEmailDispatcher optionalEmailDispatcher;

    private SavedSearchServiceImpl savedSearchService;
    private SavedSearchMatcherService matcherService;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        savedSearchService = new SavedSearchServiceImpl(savedSearchRepository, categoryRepository, props, clock);
        matcherService = new SavedSearchMatcherService(
                new DirectTransactionTemplate(),
                auctionRepository,
                productRepository,
                categoryRepository,
                savedSearchRepository,
                userRepository,
                notificationService,
                emailPreferenceService,
                optionalEmailDispatcher,
                props,
                clock
        );
    }

    @Test
    @DisplayName("SavedSearchService: tạo, tự sinh nhãn, chặn giới hạn 10, tăng useCount và xóa đúng chủ")
    void savedSearchCrudAndLimits() {
        Category watchCat = Category.builder().id(2L).name("Đồng hồ & Trang sức").build();
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(watchCat));
        when(savedSearchRepository.countByUserId(10L)).thenReturn(0L);
        when(savedSearchRepository.saveAndFlush(any(SavedSearch.class))).thenAnswer(inv -> {
            SavedSearch s = inv.getArgument(0);
            if (s.getId() == null) s.setId(101L);
            return s;
        });

        SavedSearchResponse created = savedSearchService.createSavedSearch(10L, new CreateSavedSearchRequest(
                null, "Seiko", 2L, BigDecimal.valueOf(1_000_000), BigDecimal.valueOf(5_000_000), "sellerRating,desc"
        ));
        assertThat(created.label()).contains("Seiko").contains("Đồng hồ");
        assertThat(created.categoryName()).isEqualTo("Đồng hồ & Trang sức");

        // Reject empty criteria
        assertThatThrownBy(() -> savedSearchService.createSavedSearch(
                10L, new CreateSavedSearchRequest("Empty", null, null, null, null, null)
        )).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);

        // Reject limit exceeded (10)
        when(savedSearchRepository.countByUserId(10L)).thenReturn(10L);
        assertThatThrownBy(() -> savedSearchService.createSavedSearch(
                10L, new CreateSavedSearchRequest("Over", "Rolex", null, null, null, null)
        )).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(ErrorCode.SAVED_SEARCH_LIMIT_EXCEEDED);

        // Use increments useCount & updates lastUsedAt
        SavedSearch entity = SavedSearch.builder().id(101L).userId(10L).label("Seiko").useCount(2).build();
        when(savedSearchRepository.findById(101L)).thenReturn(Optional.of(entity));
        SavedSearchResponse used = savedSearchService.useSavedSearch(10L, 101L);
        assertThat(used.useCount()).isEqualTo(3);
        assertThat(used.lastUsedAt()).isEqualTo(NOW);

        // Delete checks ownership
        assertThatThrownBy(() -> savedSearchService.deleteSavedSearch(99L, 101L))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.FORBIDDEN);

        savedSearchService.deleteSavedSearch(10L, 101L);
        verify(savedSearchRepository).delete(entity);
    }

    @Test
    @DisplayName("SavedSearchMatcher: khớp danh mục cha-con, khử trùng theo userId, bỏ seller/BANNED và tuân thủ email pref")
    void matcher_MatchesParentCategoryDedupesAndRespectsEmailPref() {
        Category parent = Category.builder().id(2L).name("Đồng hồ & Trang sức").build();
        Category child = Category.builder().id(21L).name("Đồng hồ cổ").parent(parent).build();

        Auction active = Auction.builder()
                .id(500L).productId(50L).sellerId(1L).status(AuctionStatus.ACTIVE)
                .currentPrice(BigDecimal.valueOf(3_000_000))
                .endTime(NOW.plusSeconds(3600))
                .build();
        Product product = Product.builder()
                .id(50L).sellerId(1L).categoryId(21L).title("Đồng hồ Seiko 6139 cổ")
                .status(ProductStatus.IN_AUCTION)
                .build();

        SavedSearch s1User2 = SavedSearch.builder()
                .id(1L).userId(2L).label("Tìm Seiko").queryText("seiko").categoryId(2L)
                .minPrice(BigDecimal.valueOf(1_000_000)).maxPrice(BigDecimal.valueOf(5_000_000)).build();
        SavedSearch s2User2Dup = SavedSearch.builder()
                .id(2L).userId(2L).label("Đồng hồ chung").categoryId(21L).build();
        SavedSearch sUser3OptIn = SavedSearch.builder()
                .id(3L).userId(3L).label("Seiko dưới 4tr").queryText("SEIKO")
                .maxPrice(BigDecimal.valueOf(4_000_000)).build();
        SavedSearch sBannedUser4 = SavedSearch.builder()
                .id(4L).userId(4L).label("Banned search").categoryId(2L).build();

        when(auctionRepository.findById(500L)).thenReturn(Optional.of(active));
        when(productRepository.findById(50L)).thenReturn(Optional.of(product));
        when(auctionRepository.markSavedSearchNotifiedIfNull(500L, NOW)).thenReturn(1);
        when(savedSearchRepository.findActiveCandidatesExcludingSeller(1L))
                .thenReturn(List.of(s1User2, s2User2Dup, sUser3OptIn, sBannedUser4));
        when(categoryRepository.findById(21L)).thenReturn(Optional.of(child));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(2L).email("u2@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build(),
                User.builder().id(3L).email("u3@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build(),
                User.builder().id(4L).email("u4@omnibid.local").role(UserRole.USER).status(UserStatus.BANNED).build()
        ));
        when(emailPreferenceService.isEnabledBatch(any(), eq(OptionalEmailType.SAVED_SEARCH_MATCH)))
                .thenReturn(Map.of(2L, false, 3L, true, 4L, true));

        matcherService.matchOneAuction(500L, NOW);

        // User 2 gets exactly 1 notification (deduped) and NO email (pref=false)
        verify(notificationService, times(1))
                .notify(eq(2L), eq(NotificationType.SAVED_SEARCH_MATCH), anyString(), anyString(), eq("AUCTION"), eq(500L));
        verify(optionalEmailDispatcher, never())
                .dispatchSavedSearchMatch(argThat(u -> u.getId().equals(2L)), any(), any(), any(), any(), any());

        // User 3 gets 1 notification AND email (pref=true)
        verify(notificationService, times(1))
                .notify(eq(3L), eq(NotificationType.SAVED_SEARCH_MATCH), anyString(), anyString(), eq("AUCTION"), eq(500L));
        verify(optionalEmailDispatcher, times(1))
                .dispatchSavedSearchMatch(argThat(u -> u.getId().equals(3L)), eq("Seiko dưới 4tr"), eq(500L), any(), any(), any());

        // Banned user 4 gets neither
        verify(notificationService, never()).notify(eq(4L), any(), any(), any(), any(), any());
    }
}
