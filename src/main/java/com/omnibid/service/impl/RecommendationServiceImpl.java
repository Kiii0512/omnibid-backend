package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.auction.RecommendedAuctionItemResponse;
import com.omnibid.dto.auction.RecommendedAuctionResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.entity.UserAuctionView;
import com.omnibid.entity.Watchlist;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserAuctionViewRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.WatchlistRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.RecommendationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class RecommendationServiceImpl implements RecommendationService {

    private static final int CANDIDATE_POOL_SIZE = 200;
    private static final int HISTORY_LIMIT = 50;
    private static final int MIN_LIMIT = 1;
    private static final int MAX_LIMIT = 24;
    private static final long VIEW_DEBOUNCE_SECONDS = 30L;

    private final AuctionRepository auctionRepository;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final CategoryRepository categoryRepository;
    private final UserAuctionViewRepository userAuctionViewRepository;
    private final BidRepository bidRepository;
    private final WatchlistRepository watchlistRepository;
    private final ShopRepository shopRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    @Autowired
    public RecommendationServiceImpl(
            AuctionRepository auctionRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            CategoryRepository categoryRepository,
            UserAuctionViewRepository userAuctionViewRepository,
            BidRepository bidRepository,
            WatchlistRepository watchlistRepository,
            ShopRepository shopRepository,
            UserRepository userRepository,
            Clock clock
    ) {
        this.auctionRepository = auctionRepository;
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.categoryRepository = categoryRepository;
        this.userAuctionViewRepository = userAuctionViewRepository;
        this.bidRepository = bidRepository;
        this.watchlistRepository = watchlistRepository;
        this.shopRepository = shopRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    public RecommendationServiceImpl(
            AuctionRepository auctionRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            CategoryRepository categoryRepository,
            UserAuctionViewRepository userAuctionViewRepository,
            BidRepository bidRepository,
            Clock clock
    ) {
        this(auctionRepository, productRepository, productImageRepository, categoryRepository,
                userAuctionViewRepository, bidRepository, null, null, null, clock);
    }

    @Override
    @Transactional(noRollbackFor = DataIntegrityViolationException.class)
    public void recordView(Long auctionId, CurrentUser currentUser) {
        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá"));

        if (currentUser == null || auction.getSellerId().equals(currentUser.id())) {
            return;
        }

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        if (product == null || product.getCategoryId() == null) {
            return;
        }

        Instant now = clock.instant();
        Long userId = currentUser.id();
        Optional<UserAuctionView> existingOpt = userAuctionViewRepository.findByUserIdAndAuctionId(userId, auctionId);
        if (existingOpt.isPresent()) {
            UserAuctionView existing = existingOpt.get();
            boolean pastDebounce = existing.getLastViewedAt() == null
                    || Duration.between(existing.getLastViewedAt(), now).getSeconds() > VIEW_DEBOUNCE_SECONDS;
            if (pastDebounce) {
                existing.setViewCount(existing.getViewCount() + 1);
            }
            existing.setLastViewedAt(now);
            existing.setCategoryId(product.getCategoryId());
            userAuctionViewRepository.save(existing);
            return;
        }

        UserAuctionView created = UserAuctionView.builder()
                .userId(userId)
                .auctionId(auctionId)
                .categoryId(product.getCategoryId())
                .viewCount(1)
                .lastViewedAt(now)
                .build();
        try {
            userAuctionViewRepository.saveAndFlush(created);
        } catch (DataIntegrityViolationException ex) {
            log.debug("Concurrent view insert for userId={} auctionId={}, ignoring duplicate", userId, auctionId);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public RecommendedAuctionResponse getRecommendedAuctions(CurrentUser currentUser, int limit, Long seed) {
        int safeLimit = Math.min(Math.max(limit, MIN_LIMIT), MAX_LIMIT);
        Long currentUserId = currentUser != null ? currentUser.id() : null;
        Instant now = clock.instant();
        long effectiveSeed = seed != null ? seed : (now.toEpochMilli() ^ System.nanoTime());

        List<Auction> pool = auctionRepository.findActiveRecommendationPool(
                currentUserId, PageRequest.of(0, CANDIDATE_POOL_SIZE)
        );
        if (pool.isEmpty()) {
            return new RecommendedAuctionResponse("RANDOM", List.of());
        }

        List<UserAuctionView> views = currentUserId != null
                ? userAuctionViewRepository.findByUserIdOrderByLastViewedAtDesc(
                        currentUserId, PageRequest.of(0, HISTORY_LIMIT))
                : List.of();
        List<Bid> bids = currentUserId != null
                ? bidRepository.findByBidderIdOrderByCreatedAtDesc(
                        currentUserId, PageRequest.of(0, HISTORY_LIMIT)).getContent()
                : List.of();
        List<Watchlist> watchlists = (currentUserId != null && watchlistRepository != null)
                ? watchlistRepository.findByUserIdOrderByCreatedAtDesc(
                        currentUserId, PageRequest.of(0, HISTORY_LIMIT))
                : List.of();

        if (currentUserId == null || (views.isEmpty() && bids.isEmpty() && watchlists.isEmpty())) {
            List<Auction> shuffled = new ArrayList<>(pool);
            Collections.shuffle(shuffled, new Random(effectiveSeed));
            List<Auction> selected = shuffled.subList(0, Math.min(safeLimit, shuffled.size()));
            EnrichmentData enrichment = loadEnrichment(selected, List.of());
            List<RecommendedAuctionItemResponse> items = selected.stream()
                    .map(a -> toItem(a, enrichment, "RANDOM_COLD_START", "Gợi ý dành cho bạn", 0.0))
                    .toList();
            return new RecommendedAuctionResponse("RANDOM", items);
        }

        Set<Long> historyAuctionIds = new HashSet<>();
        views.forEach(v -> historyAuctionIds.add(v.getAuctionId()));
        bids.forEach(b -> historyAuctionIds.add(b.getAuctionId()));
        watchlists.forEach(w -> historyAuctionIds.add(w.getAuctionId()));
        List<Auction> historyAuctions = historyAuctionIds.isEmpty()
                ? List.of()
                : auctionRepository.findAllById(historyAuctionIds);

        EnrichmentData enrichment = loadEnrichment(pool, historyAuctions);
        RecommendationScorer.UserInterestProfile profile = RecommendationScorer.buildProfile(
                views, bids, watchlists, historyAuctions, enrichment.products(), enrichment.categories(), now
        );

        List<RecommendationScorer.ScoredCandidate> scored = pool.stream()
                .map(c -> RecommendationScorer.scoreCandidate(
                        c, profile, enrichment.products(), enrichment.categories(),
                        enrichment.shopsByOwner(), enrichment.sellersById(), now))
                .toList();

        int exploreSlots = safeLimit >= 4 ? Math.max(1, Math.round(safeLimit * 0.2f)) : 0;
        int mainSlots = safeLimit - exploreSlots;

        List<RecommendationScorer.ScoredCandidate> positiveRanked = scored.stream()
                .filter(s -> s.rawScore() > 0.0)
                .sorted(Comparator.comparingDouble(RecommendationScorer.ScoredCandidate::finalScore).reversed()
                        .thenComparing(s -> s.auction().getEndTime()))
                .toList();

        List<RecommendedAuctionItemResponse> result = new ArrayList<>(safeLimit);
        Set<Long> pickedIds = new LinkedHashSet<>();

        for (RecommendationScorer.ScoredCandidate sc : positiveRanked) {
            if (result.size() >= mainSlots) {
                break;
            }
            if (pickedIds.add(sc.auction().getId())) {
                result.add(toItem(sc.auction(), enrichment, sc.reasonCode(), sc.reasonLabel(),
                        RecommendationScorer.round2(sc.finalScore())));
            }
        }

        List<RecommendationScorer.ScoredCandidate> outsideInterest = new ArrayList<>();
        List<RecommendationScorer.ScoredCandidate> otherRemaining = new ArrayList<>();
        for (RecommendationScorer.ScoredCandidate sc : scored) {
            if (pickedIds.contains(sc.auction().getId())) {
                continue;
            }
            if (sc.catScore() <= 0.0) {
                outsideInterest.add(sc);
            } else {
                otherRemaining.add(sc);
            }
        }
        Random rng = new Random(effectiveSeed);
        Collections.shuffle(outsideInterest, rng);
        Collections.shuffle(otherRemaining, rng);

        List<RecommendationScorer.ScoredCandidate> explorePool = new ArrayList<>(outsideInterest.size() + otherRemaining.size());
        explorePool.addAll(outsideInterest);
        explorePool.addAll(otherRemaining);

        for (RecommendationScorer.ScoredCandidate sc : explorePool) {
            if (result.size() >= safeLimit) {
                break;
            }
            if (pickedIds.add(sc.auction().getId())) {
                result.add(toItem(sc.auction(), enrichment, "EXPLORE_RANDOM", "Khám phá thêm",
                        RecommendationScorer.round2(sc.finalScore())));
            }
        }

        return new RecommendedAuctionResponse("PERSONALIZED", result);
    }

    private EnrichmentData loadEnrichment(List<Auction> candidates, List<Auction> historyAuctions) {
        Set<Long> productIds = new HashSet<>();
        for (Auction a : candidates) {
            if (a.getProductId() != null) productIds.add(a.getProductId());
        }
        for (Auction a : historyAuctions) {
            if (a.getProductId() != null) productIds.add(a.getProductId());
        }

        Map<Long, Product> products = productIds.isEmpty()
                ? Map.of()
                : productRepository.findAllById(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Function.identity(), (a, b) -> a));

        Set<Long> categoryIds = products.values().stream()
                .map(Product::getCategoryId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());

        Map<Long, Category> categories = new HashMap<>();
        if (!categoryIds.isEmpty()) {
            for (Category c : categoryRepository.findAllById(categoryIds)) {
                categories.put(c.getId(), c);
            }
            Set<Long> missingParentIds = categories.values().stream()
                    .map(Category::getParentId)
                    .filter(pid -> pid != null && !categories.containsKey(pid))
                    .collect(Collectors.toSet());
            if (!missingParentIds.isEmpty()) {
                for (Category p : categoryRepository.findAllById(missingParentIds)) {
                    categories.put(p.getId(), p);
                }
            }
        }

        Set<Long> candidateProductIds = candidates.stream()
                .map(Auction::getProductId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        Map<Long, List<ProductImage>> imagesByProduct = candidateProductIds.isEmpty()
                ? Map.of()
                : productImageRepository.findByProductIdInOrderByIdAsc(candidateProductIds).stream()
                        .collect(Collectors.groupingBy(ProductImage::getProductId));

        Map<Long, Shop> shopsByOwner = Map.of();
        Map<Long, User> sellersById = Map.of();
        if (shopRepository != null && !candidates.isEmpty()) {
            Set<Long> sellerIds = candidates.stream()
                    .map(Auction::getSellerId)
                    .filter(id -> id != null)
                    .collect(Collectors.toSet());
            if (!sellerIds.isEmpty()) {
                shopsByOwner = shopRepository.findByOwnerIdIn(sellerIds).stream()
                        .collect(Collectors.toMap(Shop::getOwnerId, Function.identity(), (a, b) -> a));
                if (userRepository != null) {
                    sellersById = userRepository.findAllById(sellerIds).stream()
                            .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
                }
            }
        }

        return new EnrichmentData(products, categories, imagesByProduct, shopsByOwner, sellersById);
    }

    private RecommendedAuctionItemResponse toItem(
            Auction auction,
            EnrichmentData enrichment,
            String reasonCode,
            String reasonLabel,
            double score
    ) {
        Product product = enrichment.products().get(auction.getProductId());
        Category category = product != null ? enrichment.categories().get(product.getCategoryId()) : null;
        List<ProductImage> images = enrichment.imagesByProduct().getOrDefault(auction.getProductId(), List.of());

        return new RecommendedAuctionItemResponse(
                auction.getId(),
                auction.getProductId(),
                product != null ? product.getTitle() : null,
                resolvePrimaryImageUrl(images),
                product != null ? product.getCategoryId() : null,
                category != null ? category.getName() : null,
                product != null ? product.getCustomCategoryName() : null,
                auction.getStatus(),
                auction.getStartPrice(),
                auction.getCurrentPrice(),
                auction.minNextBid(),
                auction.getBidCount() != null ? auction.getBidCount() : 0,
                auction.reserveStatus(),
                auction.getStartTime(),
                auction.getEndTime(),
                auction.getCreatedAt(),
                reasonCode,
                reasonLabel,
                score
        );
    }

    private String resolvePrimaryImageUrl(List<ProductImage> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        return images.stream()
                .filter(img -> Boolean.TRUE.equals(img.getIsPrimary()))
                .map(ProductImage::getImageUrl)
                .findFirst()
                .orElse(images.get(0).getImageUrl());
    }

    private record EnrichmentData(
            Map<Long, Product> products,
            Map<Long, Category> categories,
            Map<Long, List<ProductImage>> imagesByProduct,
            Map<Long, Shop> shopsByOwner,
            Map<Long, User> sellersById
    ) {}
}
