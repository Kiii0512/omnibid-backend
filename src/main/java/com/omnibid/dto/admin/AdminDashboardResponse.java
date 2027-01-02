package com.omnibid.dto.admin;

import com.omnibid.enums.SellerTier;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record AdminDashboardResponse(
        LocalDate from,
        LocalDate to,
        String timezone,
        Summary summary,
        List<DailyPoint> dailySeries,
        List<TopCategoryItem> topCategories,
        List<TopShopItem> topShops
) {
    public record Summary(
            long newUsers,
            long activeAuctionsNow,
            long auctionsCreated,
            long auctionsEnded,
            long auctionsUnsold,
            long ordersCreated,
            long ordersCompleted,
            long ordersExpired,
            long ordersCancelled,
            BigDecimal completedGmv,
            BigDecimal avgOrderValue,
            double paymentSuccessRate,
            double unsoldRate,
            long pendingReportsNow,
            long deactivatedShopsNow,
            long hiddenReviewsNow,
            long newReviews
    ) {}

    public record DailyPoint(
            LocalDate date,
            long newUsers,
            long auctionsCreated,
            long bidsPlaced,
            long ordersCompleted,
            BigDecimal gmv
    ) {}

    public record TopCategoryItem(
            Long categoryId,
            String categoryName,
            long auctionCount,
            long completedOrderCount,
            BigDecimal gmv
    ) {}

    public record TopShopItem(
            Long shopId,
            String shopName,
            String slug,
            SellerTier sellerTier,
            BigDecimal ratingAvg,
            int ratingCount,
            BigDecimal weightedScore,
            int completedOrdersCount
    ) {}
}
