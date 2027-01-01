package com.omnibid.service.impl;

import com.omnibid.entity.Auction;
import com.omnibid.entity.Bid;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.entity.UserAuctionView;
import com.omnibid.entity.Watchlist;
import com.omnibid.enums.SellerTier;
import com.omnibid.service.ReputationCalculator;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class RecommendationScorer {

    private static final double DECAY_DAYS = 14.0;
    private static final double BID_WEIGHT = 2.5;
    private static final double WATCHLIST_WEIGHT = 1.8;
    private static final double SAME_CATEGORY_WEIGHT = 5.0;
    private static final double SAME_PARENT_WEIGHT = 2.0;
    private static final double KEYWORD_MATCH_STEP = 0.8;
    private static final double KEYWORD_MATCH_CAP = 3.2;
    private static final double PRICE_BAND_BONUS = 1.2;
    private static final double TOP_RATED_BONUS = 0.5;
    private static final double TRUSTED_BONUS = 0.25;
    private static final double REPUTATION_SCORE_BONUS_CAP = 0.1;

    private static final Set<String> STOPWORDS = Set.of(
            "va", "cua", "cho", "voi", "cac", "nhung", "mot", "hai", "ba", "bon", "nam",
            "san", "pham", "hang", "chinh", "moi", "cu", "gia", "tot", "dep", "cao", "cap",
            "loai", "mau", "size", "full", "box", "the", "and", "for", "with", "pro", "new"
    );

    record UserInterestProfile(
            Map<Long, Double> categoryAffinity,
            Map<Long, Double> parentAffinity,
            Set<String> tokens,
            double medianPrice,
            Map<Long, Instant> recentViewedAt
    ) {}

    record ScoredCandidate(
            Auction auction,
            double rawScore,
            double finalScore,
            double catScore,
            String reasonCode,
            String reasonLabel
    ) {}

    private RecommendationScorer() {}

    static UserInterestProfile buildProfile(
            List<UserAuctionView> views,
            List<Bid> bids,
            List<Auction> historyAuctions,
            Map<Long, Product> products,
            Map<Long, Category> categories,
            Instant now
    ) {
        return buildProfile(views, bids, List.of(), historyAuctions, products, categories, now);
    }

    static UserInterestProfile buildProfile(
            List<UserAuctionView> views,
            List<Bid> bids,
            List<Watchlist> watchlists,
            List<Auction> historyAuctions,
            Map<Long, Product> products,
            Map<Long, Category> categories,
            Instant now
    ) {
        Map<Long, Auction> historyMap = historyAuctions.stream()
                .collect(Collectors.toMap(Auction::getId, Function.identity(), (a, b) -> a));

        Map<Long, Double> rawCatWeights = new HashMap<>();
        Map<Long, Double> rawParentWeights = new HashMap<>();
        Set<String> tokens = new HashSet<>();
        List<Double> prices = new ArrayList<>();
        Map<Long, Instant> recentViewedAt = new HashMap<>();

        for (UserAuctionView v : views) {
            Instant viewedAt = v.getLastViewedAt() != null ? v.getLastViewedAt() : now;
            double decay = decayFactor(viewedAt, now);
            int effViews = Math.min(Math.max(v.getViewCount(), 1), 5);
            double weight = decay * (1.0 + 0.3 * Math.log(effViews));
            recentViewedAt.put(v.getAuctionId(), viewedAt);

            Long catId = v.getCategoryId();
            Auction auc = historyMap.get(v.getAuctionId());
            Product prod = auc != null ? products.get(auc.getProductId()) : null;
            if (catId == null && prod != null) {
                catId = prod.getCategoryId();
            }
            addCategoryWeight(catId, weight, categories, rawCatWeights, rawParentWeights);
            if (prod != null) {
                tokens.addAll(extractTokens(prod.getTitle()));
                tokens.addAll(extractTokens(prod.getCustomCategoryName()));
            }
            if (auc != null && auc.getCurrentPrice() != null) {
                prices.add(auc.getCurrentPrice().doubleValue());
            }
        }

        for (Bid b : bids) {
            Instant bidTime = b.getCreatedAt() != null ? b.getCreatedAt() : now;
            double weight = BID_WEIGHT * decayFactor(bidTime, now);
            Auction auc = historyMap.get(b.getAuctionId());
            Product prod = auc != null ? products.get(auc.getProductId()) : null;
            if (prod != null) {
                addCategoryWeight(prod.getCategoryId(), weight, categories, rawCatWeights, rawParentWeights);
                tokens.addAll(extractTokens(prod.getTitle()));
                tokens.addAll(extractTokens(prod.getCustomCategoryName()));
            }
            if (b.getAmount() != null) {
                prices.add(b.getAmount().doubleValue());
            }
        }

        if (watchlists != null) {
            for (Watchlist w : watchlists) {
                Instant watchTime = w.getCreatedAt() != null ? w.getCreatedAt() : now;
                double weight = WATCHLIST_WEIGHT * decayFactor(watchTime, now);
                Auction auc = historyMap.get(w.getAuctionId());
                Product prod = auc != null ? products.get(auc.getProductId()) : null;
                if (prod != null) {
                    addCategoryWeight(prod.getCategoryId(), weight, categories, rawCatWeights, rawParentWeights);
                    tokens.addAll(extractTokens(prod.getTitle()));
                    tokens.addAll(extractTokens(prod.getCustomCategoryName()));
                }
                if (auc != null && auc.getCurrentPrice() != null) {
                    prices.add(auc.getCurrentPrice().doubleValue());
                }
            }
        }

        return new UserInterestProfile(
                normalizeMap(rawCatWeights),
                normalizeMap(rawParentWeights),
                tokens,
                computeMedian(prices),
                recentViewedAt
        );
    }

    static ScoredCandidate scoreCandidate(
            Auction candidate,
            UserInterestProfile profile,
            Map<Long, Product> products,
            Map<Long, Category> categories,
            Instant now
    ) {
        return scoreCandidate(candidate, profile, products, categories, Map.of(), Map.of(), now);
    }

    static ScoredCandidate scoreCandidate(
            Auction candidate,
            UserInterestProfile profile,
            Map<Long, Product> products,
            Map<Long, Category> categories,
            Map<Long, Shop> shopsByOwner,
            Map<Long, User> sellersById,
            Instant now
    ) {
        Product product = products.get(candidate.getProductId());
        Category category = product != null ? categories.get(product.getCategoryId()) : null;
        Long catId = category != null ? category.getId() : (product != null ? product.getCategoryId() : null);
        Long parentId = category != null ? category.getParentId() : null;
        Category parentCategory = parentId != null ? categories.get(parentId) : null;

        double catScore = catId != null
                ? SAME_CATEGORY_WEIGHT * profile.categoryAffinity().getOrDefault(catId, 0.0)
                : 0.0;
        double parentScore = parentId != null
                ? SAME_PARENT_WEIGHT * profile.parentAffinity().getOrDefault(parentId, 0.0)
                : 0.0;

        int matchedTokens = 0;
        if (product != null && !profile.tokens().isEmpty()) {
            Set<String> candidateTokens = new HashSet<>(extractTokens(product.getTitle()));
            candidateTokens.addAll(extractTokens(product.getCustomCategoryName()));
            for (String token : candidateTokens) {
                if (profile.tokens().contains(token)) {
                    matchedTokens++;
                }
            }
        }
        double keywordScore = Math.min(KEYWORD_MATCH_CAP, matchedTokens * KEYWORD_MATCH_STEP);

        double priceScore = 0.0;
        if (profile.medianPrice() > 0 && candidate.getCurrentPrice() != null) {
            double price = candidate.getCurrentPrice().doubleValue();
            if (price >= profile.medianPrice() * 0.4 && price <= profile.medianPrice() * 2.5) {
                priceScore = PRICE_BAND_BONUS;
            }
        }

        double rawScore = catScore + parentScore + keywordScore + priceScore;
        double reputationBonus = rawScore > 0.0
                ? computeReputationBonus(candidate.getSellerId(), shopsByOwner, sellersById)
                : 0.0;
        double recentPenalty = 0.0;
        Instant viewedAt = profile.recentViewedAt().get(candidate.getId());
        if (viewedAt != null) {
            double hoursSince = Math.max(0.0, Duration.between(viewedAt, now).toMinutes() / 60.0);
            if (hoursSince < 72.0) {
                recentPenalty = 1.5 * Math.exp(-hoursSince / 12.0);
            }
        }
        double finalScore = Math.max(0.0, rawScore + reputationBonus - recentPenalty);

        String reasonCode;
        String reasonLabel;
        if (catScore > 0.0 && catScore >= parentScore && catScore >= keywordScore) {
            reasonCode = "SAME_CATEGORY";
            reasonLabel = category != null ? "Vì bạn hay xem " + category.getName() : "Cùng danh mục bạn quan tâm";
        } else if (parentScore > 0.0 && parentScore >= keywordScore) {
            reasonCode = "SIMILAR_GROUP";
            reasonLabel = parentCategory != null ? "Cùng nhóm " + parentCategory.getName() : "Cùng nhóm sản phẩm bạn quan tâm";
        } else if (keywordScore > 0.0) {
            reasonCode = "KEYWORD_MATCH";
            reasonLabel = "Tương tự sản phẩm bạn đã xem";
        } else if (priceScore > 0.0) {
            reasonCode = "KEYWORD_MATCH";
            reasonLabel = "Phù hợp tầm giá bạn quan tâm";
        } else {
            reasonCode = "EXPLORE_RANDOM";
            reasonLabel = "Khám phá thêm";
        }

        return new ScoredCandidate(candidate, rawScore, finalScore, catScore, reasonCode, reasonLabel);
    }

    static Set<String> extractTokens(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace("đ", "d")
                .replace("Đ", "d")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
        if (normalized.isEmpty()) {
            return Set.of();
        }
        Set<String> tokens = new HashSet<>();
        for (String part : normalized.split("\\s+")) {
            if (part.length() >= 2 && !STOPWORDS.contains(part)) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static void addCategoryWeight(
            Long categoryId,
            double weight,
            Map<Long, Category> categories,
            Map<Long, Double> rawCatWeights,
            Map<Long, Double> rawParentWeights
    ) {
        if (categoryId == null) {
            return;
        }
        rawCatWeights.merge(categoryId, weight, Double::sum);
        Category category = categories.get(categoryId);
        if (category != null && category.getParentId() != null) {
            rawParentWeights.merge(category.getParentId(), weight, Double::sum);
        }
    }

    private static Map<Long, Double> normalizeMap(Map<Long, Double> raw) {
        if (raw.isEmpty()) {
            return Map.of();
        }
        double max = raw.values().stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
        if (max <= 0.0) {
            return Map.of();
        }
        Map<Long, Double> normalized = new HashMap<>(raw.size());
        for (Map.Entry<Long, Double> e : raw.entrySet()) {
            normalized.put(e.getKey(), e.getValue() / max);
        }
        return normalized;
    }

    private static double decayFactor(Instant eventTime, Instant now) {
        long seconds = Math.max(0L, Duration.between(eventTime, now).getSeconds());
        return Math.exp(-(seconds / 86400.0) / DECAY_DAYS);
    }

    private static double computeMedian(List<Double> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int mid = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(mid) : (sorted.get(mid - 1) + sorted.get(mid)) / 2.0;
    }

    private static double computeReputationBonus(
            Long sellerId,
            Map<Long, Shop> shopsByOwner,
            Map<Long, User> sellersById
    ) {
        if (sellerId == null || shopsByOwner == null || shopsByOwner.isEmpty()) {
            return 0.0;
        }
        Shop shop = shopsByOwner.get(sellerId);
        if (shop == null) {
            return 0.0;
        }
        User seller = sellersById != null ? sellersById.get(sellerId) : null;
        int warnings = seller != null ? seller.getWarningCount() : 0;
        SellerTier tier = ReputationCalculator.resolveSellerTier(
                shop.getCompletedOrdersCount(),
                shop.getRatingCount(),
                shop.getWeightedScore(),
                warnings
        );
        double bonus = switch (tier) {
            case TOP_RATED -> TOP_RATED_BONUS;
            case TRUSTED -> TRUSTED_BONUS;
            case NEW -> 0.0;
        };
        BigDecimal weighted = shop.getWeightedScore();
        if (weighted != null && weighted.doubleValue() > 4.0) {
            bonus += Math.min(REPUTATION_SCORE_BONUS_CAP, (weighted.doubleValue() - 4.0) * 0.1);
        }
        return bonus;
    }
}
