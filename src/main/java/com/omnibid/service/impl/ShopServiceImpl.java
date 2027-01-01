package com.omnibid.service.impl;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.ImageValidator;
import com.omnibid.common.MaskingUtils;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SearchKeywordUtils;
import com.omnibid.common.SortWhitelist;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auction.AuctionSummaryResponse;
import com.omnibid.dto.review.ReviewResponse;
import com.omnibid.dto.review.ReviewSummaryPageResponse;
import com.omnibid.dto.shop.ShopBannerResponse;
import com.omnibid.dto.shop.ShopResponse;
import com.omnibid.dto.shop.UpdateShopRequest;
import com.omnibid.dto.storage.StoredImage;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Review;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ReviewRole;
import com.omnibid.enums.SellerTier;
import com.omnibid.mapper.AuctionMapper;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.specification.AuctionSpecification;
import com.omnibid.service.ImageStorageService;
import com.omnibid.service.ReputationCalculator;
import com.omnibid.service.ShopService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ShopServiceImpl implements ShopService {

    private static final Set<String> SHOP_SORT_FIELDS = Set.of(
            "weightedScore", "ratingAvg", "ratingCount", "completedOrdersCount", "createdAt", "shopName"
    );

    private static final Set<String> SHOP_AUCTION_SORTS = Set.of(
            "endTime,asc", "createdAt,desc", "currentPrice,asc", "currentPrice,desc", "sellerRating,desc"
    );

    private static final Set<String> REVIEW_SORT_FIELDS = Set.of("createdAt", "rating", "updatedAt");

    private final ShopRepository shopRepository;
    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final ReviewRepository reviewRepository;
    private final AuctionMapper auctionMapper;
    private final ImageValidator imageValidator;
    private final ImageStorageService imageStorageService;
    private final AfterCommitExecutor afterCommitExecutor;
    private final TransactionTemplate transactionTemplate;
    private final AppProperties appProperties;

    @Value("${cloudinary.folder:omnibid}")
    private String cloudinaryFolder = "omnibid";

    @Autowired
    public ShopServiceImpl(
            ShopRepository shopRepository,
            UserRepository userRepository,
            AuctionRepository auctionRepository,
            ReviewRepository reviewRepository,
            AuctionMapper auctionMapper,
            ImageValidator imageValidator,
            ImageStorageService imageStorageService,
            AfterCommitExecutor afterCommitExecutor,
            TransactionTemplate transactionTemplate,
            AppProperties appProperties
    ) {
        this.shopRepository = shopRepository;
        this.userRepository = userRepository;
        this.auctionRepository = auctionRepository;
        this.reviewRepository = reviewRepository;
        this.auctionMapper = auctionMapper;
        this.imageValidator = imageValidator;
        this.imageStorageService = imageStorageService;
        this.afterCommitExecutor = afterCommitExecutor;
        this.transactionTemplate = transactionTemplate;
        this.appProperties = appProperties;
    }

    @Override
    @Transactional
    public Shop ensureShopExistsForUser(Long ownerId) {
        return shopRepository.findByOwnerId(ownerId)
                .orElseGet(() -> createDefaultShop(ownerId));
    }

    @Override
    @Transactional
    public void incrementCompletedOrders(Long ownerId) {
        if (ownerId == null) {
            return;
        }
        ensureShopExistsForUser(ownerId);
        shopRepository.incrementCompletedOrdersCount(ownerId);
    }

    @Override
    @Transactional
    public void recomputeSellerStats(Long ownerId) {
        ensureShopExistsForUser(ownerId);
        ReviewSummaryHelper.AggregatedRating stats = ReviewSummaryHelper.extractStats(
                reviewRepository.aggregateRatingStats(ownerId, ReviewRole.BUYER_TO_SELLER)
        );
        AppProperties.Reputation repProps = appProperties.getReputation();
        BigDecimal weighted = ReputationCalculator.computeWeightedScore(
                stats.avg(), stats.count(), repProps.getBayesianMinVotes(), repProps.getBayesianPrior()
        );
        shopRepository.updateRatingStats(ownerId, stats.avg(), stats.count(), weighted);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ShopResponse> getPublicShops(String keyword, Pageable pageable) {
        SortWhitelist.validate(pageable, SHOP_SORT_FIELDS);
        String escaped = SearchKeywordUtils.escapeLike(keyword);
        Page<Shop> page = shopRepository.findPublicShops(escaped, pageable);
        List<Shop> shops = page.getContent();
        if (shops.isEmpty()) {
            return PageResponse.from(page, s -> null);
        }

        Set<Long> ownerIds = shops.stream().map(Shop::getOwnerId).collect(Collectors.toSet());
        Map<Long, User> owners = userRepository.findAllById(ownerIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
        Map<Long, Long> activeCounts = loadActiveAuctionCounts(ownerIds);

        return PageResponse.from(page, shop -> toShopResponse(
                shop, owners.get(shop.getOwnerId()), activeCounts.getOrDefault(shop.getOwnerId(), 0L)
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public ShopResponse getPublicShop(String slugOrId) {
        ResolvedShop resolved = resolvePublicShop(slugOrId);
        Map<Long, Long> activeCounts = loadActiveAuctionCounts(Set.of(resolved.shop().getOwnerId()));
        return toShopResponse(
                resolved.shop(),
                resolved.owner(),
                activeCounts.getOrDefault(resolved.shop().getOwnerId(), 0L)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AuctionSummaryResponse> getShopAuctions(
            String slugOrId,
            AuctionStatus status,
            Long viewerId,
            Pageable pageable
    ) {
        SortWhitelist.validateDirections(pageable, SHOP_AUCTION_SORTS);
        ResolvedShop resolved = resolvePublicShop(slugOrId);

        boolean prioritizeActiveFirst = status == null && isEndTimeAscSort(pageable);
        boolean hasSellerRatingSort = isSellerRatingSort(pageable);
        Sort prioritySort = prioritizeActiveFirst ? pageable.getSort() : null;
        Sort customSort = (!prioritizeActiveFirst && hasSellerRatingSort) ? pageable.getSort() : null;
        Pageable effectivePageable = (prioritizeActiveFirst || hasSellerRatingSort) ? stripSort(pageable) : pageable;

        Page<Auction> page = auctionRepository.findAll(
                AuctionSpecification.publicFilterForSeller(resolved.shop().getOwnerId(), status, prioritySort, customSort),
                effectivePageable
        );
        return auctionMapper.toSummaryPage(page, viewerId);
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewSummaryPageResponse getShopReviews(String slugOrId, Pageable pageable) {
        SortWhitelist.validate(pageable, REVIEW_SORT_FIELDS);
        ResolvedShop resolved = resolvePublicShop(slugOrId);
        Shop shop = resolved.shop();

        Page<Review> reviewPage = reviewRepository.findByRevieweeIdAndReviewRoleAndIsHiddenFalse(
                shop.getOwnerId(), ReviewRole.BUYER_TO_SELLER, pageable
        );

        Map<Integer, Long> breakdown = ReviewSummaryHelper.buildBreakdown(
                reviewRepository.countRatingBreakdown(shop.getOwnerId(), ReviewRole.BUYER_TO_SELLER)
        );
        Map<Long, User> reviewers = ReviewSummaryHelper.loadReviewers(userRepository, reviewPage.getContent());

        PageResponse<ReviewResponse> mappedPage = PageResponse.from(reviewPage, r -> {
            User reviewer = reviewers.get(r.getReviewerId());
            return ReviewSummaryHelper.toReviewResponse(
                    r, MaskingUtils.maskName(reviewer != null ? reviewer.getFullName() : null)
            );
        });

        return new ReviewSummaryPageResponse(
                shop.getRatingAvg() != null ? shop.getRatingAvg() : ReviewSummaryHelper.ZERO_AVG,
                shop.getRatingCount(),
                shop.getWeightedScore() != null ? shop.getWeightedScore() : ReviewSummaryHelper.ZERO_WEIGHTED,
                breakdown,
                mappedPage
        );
    }

    @Override
    @Transactional
    public ShopResponse getMyShop(Long userId) {
        Shop shop = ensureShopExistsForUser(userId);
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        Map<Long, Long> activeCounts = loadActiveAuctionCounts(Set.of(userId));
        return toShopResponse(shop, owner, activeCounts.getOrDefault(userId, 0L));
    }

    @Override
    @Transactional
    public ShopResponse updateMyShop(Long userId, UpdateShopRequest request) {
        Shop shop = ensureShopExistsForUser(userId);
        shop.setShopName(request.shopName().trim());
        shop.setDescription(request.description() == null || request.description().isBlank()
                ? null
                : request.description().trim());

        if (request.slug() != null && !request.slug().isBlank()) {
            String normalizedSlug = request.slug().trim().toLowerCase(Locale.ROOT);
            if (!normalizedSlug.equals(shop.getSlug())
                    && shopRepository.existsBySlugAndIdNot(normalizedSlug, shop.getId())) {
                throw new BusinessException(ErrorCode.SHOP_SLUG_ALREADY_EXISTS);
            }
            shop.setSlug(normalizedSlug);
        }

        Shop saved;
        try {
            saved = shopRepository.saveAndFlush(shop);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.SHOP_SLUG_ALREADY_EXISTS);
        }

        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        Map<Long, Long> activeCounts = loadActiveAuctionCounts(Set.of(userId));
        return toShopResponse(saved, owner, activeCounts.getOrDefault(userId, 0L));
    }

    @Override
    public ShopBannerResponse updateShopBanner(Long userId, MultipartFile file) {
        ImageValidator.ValidatedImage validated = imageValidator.validate(file);
        String folder = normalizeBaseFolder() + "/shops";
        StoredImage uploaded = imageStorageService.upload(validated.bytes(), folder);

        try {
            return transactionTemplate.execute(status -> {
                Shop shop = ensureShopExistsForUser(userId);
                String oldPublicId = shop.getBannerPublicId();
                shop.setBannerUrl(uploaded.url());
                shop.setBannerPublicId(uploaded.publicId());
                shopRepository.save(shop);

                if (oldPublicId != null && !oldPublicId.isBlank() && !oldPublicId.equals(uploaded.publicId())) {
                    afterCommitExecutor.runAfterCommit(() -> imageStorageService.delete(oldPublicId));
                }
                return new ShopBannerResponse(uploaded.url());
            });
        } catch (RuntimeException ex) {
            imageStorageService.delete(uploaded.publicId());
            throw ex;
        }
    }

    private Shop createDefaultShop(Long ownerId) {
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        String baseName = owner.getFullName() != null && !owner.getFullName().isBlank()
                ? owner.getFullName().trim()
                : "Shop #" + ownerId;
        if (baseName.length() > 100) {
            baseName = baseName.substring(0, 100);
        }
        String candidateSlug = "shop-" + ownerId;
        if (shopRepository.existsBySlug(candidateSlug)) {
            candidateSlug = "shop-" + ownerId + "-" + System.currentTimeMillis();
        }
        Shop shop = Shop.builder()
                .ownerId(ownerId)
                .shopName(baseName)
                .slug(candidateSlug)
                .ratingAvg(ReviewSummaryHelper.ZERO_AVG)
                .ratingCount(0)
                .weightedScore(ReviewSummaryHelper.ZERO_WEIGHTED)
                .completedOrdersCount(0)
                .isActive(true)
                .build();
        try {
            return shopRepository.saveAndFlush(shop);
        } catch (DataIntegrityViolationException ex) {
            return shopRepository.findByOwnerId(ownerId).orElseThrow(() -> ex);
        }
    }

    private ResolvedShop resolvePublicShop(String slugOrId) {
        if (slugOrId == null || slugOrId.isBlank()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy gian hàng");
        }
        String trimmed = slugOrId.trim();
        Shop shop = null;
        if (trimmed.matches("^\\d+$")) {
            try {
                shop = shopRepository.findById(Long.parseLong(trimmed)).orElse(null);
            } catch (NumberFormatException ignored) {
                shop = null;
            }
        }
        if (shop == null) {
            shop = shopRepository.findBySlug(trimmed.toLowerCase(Locale.ROOT)).orElse(null);
        }
        if (shop == null || !shop.isActive()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy gian hàng");
        }
        User owner = userRepository.findById(shop.getOwnerId()).orElse(null);
        if (owner == null || owner.isBanned()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy gian hàng");
        }
        return new ResolvedShop(shop, owner);
    }

    private ShopResponse toShopResponse(Shop shop, User owner, long activeAuctionCount) {
        int warnings = owner != null ? owner.getWarningCount() : 0;
        SellerTier tier = ReputationCalculator.resolveSellerTier(
                shop.getCompletedOrdersCount(),
                shop.getRatingCount(),
                shop.getWeightedScore(),
                warnings
        );
        return new ShopResponse(
                shop.getId(),
                shop.getOwnerId(),
                owner != null ? owner.getFullName() : null,
                owner != null ? owner.getAvatarUrl() : null,
                shop.getShopName(),
                shop.getSlug(),
                shop.getDescription(),
                shop.getBannerUrl(),
                shop.getRatingAvg() != null ? shop.getRatingAvg() : ReviewSummaryHelper.ZERO_AVG,
                shop.getRatingCount(),
                shop.getWeightedScore() != null ? shop.getWeightedScore() : ReviewSummaryHelper.ZERO_WEIGHTED,
                shop.getCompletedOrdersCount(),
                tier,
                activeAuctionCount,
                shop.isActive(),
                shop.getCreatedAt()
        );
    }

    private Map<Long, Long> loadActiveAuctionCounts(Set<Long> ownerIds) {
        if (ownerIds == null || ownerIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Object[]> rows = auctionRepository.countActiveAuctionsBySellerIds(ownerIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> map = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            if (row[0] != null && row[1] != null) {
                map.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }
        return map;
    }

    private boolean isEndTimeAscSort(Pageable pageable) {
        if (pageable == null || pageable.getSort().isUnsorted()) {
            return false;
        }
        Sort.Order firstOrder = pageable.getSort().iterator().next();
        return "endTime".equals(firstOrder.getProperty()) && firstOrder.isAscending();
    }

    private boolean isSellerRatingSort(Pageable pageable) {
        if (pageable == null || pageable.getSort().isUnsorted()) {
            return false;
        }
        for (Sort.Order order : pageable.getSort()) {
            if ("sellerRating".equals(order.getProperty())) {
                return true;
            }
        }
        return false;
    }

    private Pageable stripSort(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return Pageable.unpaged();
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
    }

    private String normalizeBaseFolder() {
        if (cloudinaryFolder == null || cloudinaryFolder.isBlank()) {
            return "omnibid";
        }
        return cloudinaryFolder.endsWith("/")
                ? cloudinaryFolder.substring(0, cloudinaryFolder.length() - 1)
                : cloudinaryFolder.trim();
    }

    private record ResolvedShop(Shop shop, User owner) {}
}
