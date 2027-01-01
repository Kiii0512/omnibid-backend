package com.omnibid.service;

import com.omnibid.enums.SellerTier;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class ReputationCalculator {

    private static final BigDecimal ZERO_SCORE = new BigDecimal("0.000");
    private static final BigDecimal TOP_RATED_MIN_SCORE = new BigDecimal("4.700");
    private static final BigDecimal TRUSTED_MIN_SCORE = new BigDecimal("4.200");

    private ReputationCalculator() {}

    public static BigDecimal computeWeightedScore(BigDecimal ratingAvg, int ratingCount, int minVotes, double prior) {
        if (ratingCount <= 0 || ratingAvg == null) {
            return ZERO_SCORE;
        }
        int safeMinVotes = Math.max(0, minVotes);
        double denominator = (double) ratingCount + safeMinVotes;
        if (denominator <= 0.0) {
            return ZERO_SCORE;
        }
        double weighted = ((ratingCount / denominator) * ratingAvg.doubleValue())
                + ((safeMinVotes / denominator) * prior);
        return BigDecimal.valueOf(weighted).setScale(3, RoundingMode.HALF_UP);
    }

    public static SellerTier resolveSellerTier(
            int completedOrdersCount,
            int ratingCount,
            BigDecimal weightedScore,
            int ownerWarningCount
    ) {
        BigDecimal score = weightedScore != null ? weightedScore : ZERO_SCORE;
        if (completedOrdersCount >= 20
                && ratingCount >= 10
                && score.compareTo(TOP_RATED_MIN_SCORE) >= 0
                && ownerWarningCount == 0) {
            return SellerTier.TOP_RATED;
        }
        if (completedOrdersCount >= 5
                && ratingCount >= 3
                && score.compareTo(TRUSTED_MIN_SCORE) >= 0
                && ownerWarningCount <= 1) {
            return SellerTier.TRUSTED;
        }
        return SellerTier.NEW;
    }
}
