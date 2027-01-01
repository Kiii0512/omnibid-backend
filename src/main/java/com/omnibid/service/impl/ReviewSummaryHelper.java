package com.omnibid.service.impl;

import com.omnibid.dto.review.ReviewResponse;
import com.omnibid.entity.Review;
import com.omnibid.entity.User;
import com.omnibid.repository.UserRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class ReviewSummaryHelper {

    static final BigDecimal ZERO_AVG = new BigDecimal("0.00");
    static final BigDecimal ZERO_WEIGHTED = new BigDecimal("0.000");

    record AggregatedRating(BigDecimal avg, int count) {}

    private ReviewSummaryHelper() {}

    static AggregatedRating extractStats(List<Object[]> rows) {
        int count = 0;
        BigDecimal avg = ZERO_AVG;
        if (rows != null && !rows.isEmpty()) {
            Object[] row = rows.get(0);
            count = row[0] != null ? ((Number) row[0]).intValue() : 0;
            if (count > 0 && row[1] != null) {
                avg = BigDecimal.valueOf(((Number) row[1]).doubleValue()).setScale(2, RoundingMode.HALF_UP);
            }
        }
        return new AggregatedRating(avg, count);
    }

    static Map<Integer, Long> buildBreakdown(List<Object[]> rows) {
        Map<Integer, Long> breakdown = new LinkedHashMap<>();
        for (int star = 1; star <= 5; star++) {
            breakdown.put(star, 0L);
        }
        if (rows != null) {
            for (Object[] row : rows) {
                if (row[0] != null && row[1] != null) {
                    int star = ((Number) row[0]).intValue();
                    if (star >= 1 && star <= 5) {
                        breakdown.put(star, ((Number) row[1]).longValue());
                    }
                }
            }
        }
        return breakdown;
    }

    static Map<Long, User> loadReviewers(UserRepository userRepository, List<Review> reviews) {
        if (reviews == null || reviews.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> ids = reviews.stream().map(Review::getReviewerId).collect(Collectors.toSet());
        return userRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
    }

    static ReviewResponse toReviewResponse(Review r, String reviewerName) {
        return new ReviewResponse(
                r.getId(),
                r.getOrderId(),
                r.getReviewerId(),
                reviewerName,
                r.getRevieweeId(),
                r.getReviewRole(),
                r.getRating(),
                r.getComment(),
                r.getEditedAt(),
                r.isHidden(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }
}
