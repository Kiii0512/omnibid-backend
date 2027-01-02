package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.config.DateTimeConfig;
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
import com.omnibid.service.ReputationCalculator;
import com.omnibid.service.admin.AdminDashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminDashboardServiceImpl implements AdminDashboardService {

    private static final int DEFAULT_RANGE_DAYS = 30;
    private static final int TOP_LIMIT = 5;

    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final BidRepository bidRepository;
    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final ReportRepository reportRepository;
    private final ShopRepository shopRepository;
    private final ReviewRepository reviewRepository;
    private final AppProperties appProperties;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public AdminDashboardResponse getDashboard(CurrentUser admin, LocalDate from, LocalDate to) {
        AdminServiceSupport.requireAdmin(admin);

        LocalDate today = Instant.now(clock).atZone(DateTimeConfig.DISPLAY_ZONE).toLocalDate();
        LocalDate effectiveTo = to != null ? to : today;
        LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(DEFAULT_RANGE_DAYS - 1L);

        validateDateRange(effectiveFrom, effectiveTo);

        Instant rangeStart = effectiveFrom.atStartOfDay(DateTimeConfig.DISPLAY_ZONE).toInstant();
        Instant rangeEnd = effectiveTo.plusDays(1).atStartOfDay(DateTimeConfig.DISPLAY_ZONE).toInstant();

        List<Instant> userCreatedTimes = userRepository.findCreatedAtInRange(rangeStart, rangeEnd);
        List<Auction> auctions = auctionRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(rangeStart, rangeEnd);
        List<Instant> bidCreatedTimes = bidRepository.findCreatedAtInRange(rangeStart, rangeEnd);
        List<Order> createdOrders = orderRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(rangeStart, rangeEnd);
        List<Order> completedOrders = orderRepository.findCompletedInRange(rangeStart, rangeEnd);

        long activeAuctionsNow = auctionRepository.countByStatus(AuctionStatus.ACTIVE);
        long pendingReportsNow = reportRepository.countByStatus(ReportStatus.PENDING);
        long deactivatedShopsNow = shopRepository.countByIsActiveFalse();
        long hiddenReviewsNow = reviewRepository.countByIsHiddenTrue();
        long newReviews = reviewRepository.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(rangeStart, rangeEnd);

        Map<LocalDate, DailyAccumulator> dailyMap = initDailyMap(effectiveFrom, effectiveTo);
        for (Instant ts : userCreatedTimes) {
            DailyAccumulator acc = dailyMap.get(toDisplayDate(ts));
            if (acc != null) acc.newUsers++;
        }
        long auctionsEnded = 0;
        long auctionsUnsold = 0;
        for (Auction a : auctions) {
            DailyAccumulator acc = dailyMap.get(toDisplayDate(a.getCreatedAt()));
            if (acc != null) acc.auctionsCreated++;
            if (a.getStatus() == AuctionStatus.ENDED) auctionsEnded++;
            else if (a.getStatus() == AuctionStatus.UNSOLD) auctionsUnsold++;
        }
        for (Instant ts : bidCreatedTimes) {
            DailyAccumulator acc = dailyMap.get(toDisplayDate(ts));
            if (acc != null) acc.bidsPlaced++;
        }

        long ordersExpired = 0;
        long ordersCancelled = 0;
        for (Order o : createdOrders) {
            if (o.getStatus() == OrderStatus.EXPIRED) ordersExpired++;
            else if (o.getStatus() == OrderStatus.CANCELLED) ordersCancelled++;
        }

        BigDecimal completedGmv = BigDecimal.ZERO;
        for (Order o : completedOrders) {
            BigDecimal price = o.getFinalPrice() != null ? o.getFinalPrice().setScale(0, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            completedGmv = completedGmv.add(price);
            Instant completedTs = o.getCompletedAt() != null ? o.getCompletedAt() : o.getCreatedAt();
            DailyAccumulator acc = dailyMap.get(toDisplayDate(completedTs));
            if (acc != null) {
                acc.ordersCompleted++;
                acc.gmv = acc.gmv.add(price);
            }
        }

        long ordersCompletedCount = completedOrders.size();
        BigDecimal avgOrderValue = ordersCompletedCount > 0
                ? completedGmv.divide(BigDecimal.valueOf(ordersCompletedCount), 0, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        double paymentSuccessRate = safeRate(ordersCompletedCount, ordersCompletedCount + ordersExpired);
        double unsoldRate = safeRate(auctionsUnsold, auctionsEnded + auctionsUnsold);

        AdminDashboardResponse.Summary summary = new AdminDashboardResponse.Summary(
                userCreatedTimes.size(),
                activeAuctionsNow,
                auctions.size(),
                auctionsEnded,
                auctionsUnsold,
                createdOrders.size(),
                ordersCompletedCount,
                ordersExpired,
                ordersCancelled,
                completedGmv,
                avgOrderValue,
                paymentSuccessRate,
                unsoldRate,
                pendingReportsNow,
                deactivatedShopsNow,
                hiddenReviewsNow,
                newReviews
        );

        List<AdminDashboardResponse.DailyPoint> dailySeries = dailyMap.entrySet().stream()
                .map(e -> new AdminDashboardResponse.DailyPoint(
                        e.getKey(),
                        e.getValue().newUsers,
                        e.getValue().auctionsCreated,
                        e.getValue().bidsPlaced,
                        e.getValue().ordersCompleted,
                        e.getValue().gmv
                ))
                .toList();

        List<AdminDashboardResponse.TopCategoryItem> topCategories = buildTopCategories(auctions, completedOrders);
        List<AdminDashboardResponse.TopShopItem> topShops = buildTopShops();

        return new AdminDashboardResponse(
                effectiveFrom,
                effectiveTo,
                DateTimeConfig.DISPLAY_ZONE.getId(),
                summary,
                dailySeries,
                topCategories,
                topShops
        );
    }

    private void validateDateRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Ngày bắt đầu không được lớn hơn ngày kết thúc",
                    Map.of("fields", Map.of("from", "Ngày bắt đầu phải nhỏ hơn hoặc bằng ngày kết thúc"))
            );
        }
        int maxDays = Math.max(1, appProperties.getAdmin().getDashboard().getMaxRangeDays());
        long span = ChronoUnit.DAYS.between(from, to) + 1;
        if (span > maxDays) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Khoảng thời gian thống kê tối đa " + maxDays + " ngày",
                    Map.of("fields", Map.of("to", "Khoảng thời gian tối đa " + maxDays + " ngày"))
            );
        }
    }

    private Map<LocalDate, DailyAccumulator> initDailyMap(LocalDate from, LocalDate to) {
        Map<LocalDate, DailyAccumulator> map = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            map.put(d, new DailyAccumulator());
        }
        return map;
    }

    private LocalDate toDisplayDate(Instant instant) {
        return instant != null ? instant.atZone(DateTimeConfig.DISPLAY_ZONE).toLocalDate() : null;
    }

    private double safeRate(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return Math.round(((double) numerator / denominator) * 10_000.0) / 10_000.0;
    }

    private List<AdminDashboardResponse.TopCategoryItem> buildTopCategories(
            List<Auction> auctions,
            List<Order> completedOrders
    ) {
        Set<Long> productIds = new HashSet<>();
        auctions.stream().map(Auction::getProductId).filter(Objects::nonNull).forEach(productIds::add);
        completedOrders.stream().map(Order::getProductId).filter(Objects::nonNull).forEach(productIds::add);
        if (productIds.isEmpty()) {
            return List.of();
        }

        Map<Long, Product> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity(), (a, b) -> a));
        Set<Long> categoryIds = products.values().stream()
                .map(Product::getCategoryId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (categoryIds.isEmpty()) {
            return List.of();
        }

        Map<Long, String> categoryNames = categoryRepository.findAllById(categoryIds).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName, (a, b) -> a));

        Map<Long, CategoryAccumulator> accMap = new HashMap<>();
        for (Auction a : auctions) {
            Product p = products.get(a.getProductId());
            if (p != null && p.getCategoryId() != null) {
                accMap.computeIfAbsent(p.getCategoryId(), k -> new CategoryAccumulator()).auctionCount++;
            }
        }
        for (Order o : completedOrders) {
            Product p = products.get(o.getProductId());
            if (p != null && p.getCategoryId() != null) {
                CategoryAccumulator acc = accMap.computeIfAbsent(p.getCategoryId(), k -> new CategoryAccumulator());
                acc.completedOrderCount++;
                if (o.getFinalPrice() != null) {
                    acc.gmv = acc.gmv.add(o.getFinalPrice().setScale(0, RoundingMode.HALF_UP));
                }
            }
        }

        return accMap.entrySet().stream()
                .map(e -> new AdminDashboardResponse.TopCategoryItem(
                        e.getKey(),
                        categoryNames.getOrDefault(e.getKey(), "Danh mục #" + e.getKey()),
                        e.getValue().auctionCount,
                        e.getValue().completedOrderCount,
                        e.getValue().gmv
                ))
                .sorted(Comparator.comparing(AdminDashboardResponse.TopCategoryItem::gmv).reversed()
                        .thenComparing(Comparator.comparingLong(AdminDashboardResponse.TopCategoryItem::auctionCount).reversed())
                        .thenComparingLong(AdminDashboardResponse.TopCategoryItem::categoryId))
                .limit(TOP_LIMIT)
                .toList();
    }

    private List<AdminDashboardResponse.TopShopItem> buildTopShops() {
        List<Shop> shops = shopRepository.findTopActiveShops(PageRequest.of(0, TOP_LIMIT));
        if (shops.isEmpty()) {
            return List.of();
        }
        Set<Long> ownerIds = shops.stream().map(Shop::getOwnerId).collect(Collectors.toSet());
        Map<Long, User> owners = userRepository.findAllById(ownerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        List<AdminDashboardResponse.TopShopItem> result = new ArrayList<>(shops.size());
        for (Shop s : shops) {
            User owner = owners.get(s.getOwnerId());
            int warnings = owner != null ? owner.getWarningCount() : 0;
            SellerTier tier = ReputationCalculator.resolveSellerTier(
                    s.getCompletedOrdersCount(), s.getRatingCount(), s.getWeightedScore(), warnings
            );
            result.add(new AdminDashboardResponse.TopShopItem(
                    s.getId(),
                    s.getShopName(),
                    s.getSlug(),
                    tier,
                    s.getRatingAvg(),
                    s.getRatingCount(),
                    s.getWeightedScore(),
                    s.getCompletedOrdersCount()
            ));
        }
        return result;
    }

    private static final class DailyAccumulator {
        long newUsers = 0;
        long auctionsCreated = 0;
        long bidsPlaced = 0;
        long ordersCompleted = 0;
        BigDecimal gmv = BigDecimal.ZERO;
    }

    private static final class CategoryAccumulator {
        long auctionCount = 0;
        long completedOrderCount = 0;
        BigDecimal gmv = BigDecimal.ZERO;
    }
}
