package com.omnibid.service;

import java.time.Duration;
import java.time.Instant;

public final class LeaderEndingSoonPolicy {

    public static final Duration SHORT_DURATION_THRESHOLD = Duration.ofHours(5);
    public static final Duration MEDIUM_DURATION_THRESHOLD = Duration.ofHours(24);

    private static final Duration DEFAULT_SHORT_LEAD = Duration.ofMinutes(3);
    private static final Duration DEFAULT_MEDIUM_LEAD = Duration.ofHours(2);
    private static final Duration DEFAULT_LONG_LEAD = Duration.ofHours(5);

    private LeaderEndingSoonPolicy() {}

    public static Duration resolveLeadTime(
            Duration auctionDuration,
            Duration shortLead,
            Duration mediumLead,
            Duration longLead
    ) {
        Duration safeShort = positiveOrDefault(shortLead, DEFAULT_SHORT_LEAD);
        Duration safeMedium = positiveOrDefault(mediumLead, DEFAULT_MEDIUM_LEAD);
        Duration safeLong = positiveOrDefault(longLead, DEFAULT_LONG_LEAD);

        if (auctionDuration == null || auctionDuration.compareTo(SHORT_DURATION_THRESHOLD) < 0) {
            return safeShort;
        }
        if (auctionDuration.compareTo(MEDIUM_DURATION_THRESHOLD) <= 0) {
            return safeMedium;
        }
        return safeLong;
    }

    public static boolean isEligible(
            Instant startTime,
            Instant endTime,
            Instant now,
            Duration shortLead,
            Duration mediumLead,
            Duration longLead
    ) {
        if (startTime == null || endTime == null || now == null) {
            return false;
        }
        Duration totalDuration = Duration.between(startTime, endTime);
        Duration remaining = Duration.between(now, endTime);
        if (totalDuration.isZero() || totalDuration.isNegative()) {
            return false;
        }
        if (remaining.isZero() || remaining.isNegative()) {
            return false;
        }
        Duration leadTime = resolveLeadTime(totalDuration, shortLead, mediumLead, longLead);
        return remaining.compareTo(leadTime) <= 0;
    }

    public static Duration maxLeadTime(Duration shortLead, Duration mediumLead, Duration longLead) {
        Duration a = positiveOrDefault(shortLead, DEFAULT_SHORT_LEAD);
        Duration b = positiveOrDefault(mediumLead, DEFAULT_MEDIUM_LEAD);
        Duration c = positiveOrDefault(longLead, DEFAULT_LONG_LEAD);
        Duration max = a.compareTo(b) >= 0 ? a : b;
        return max.compareTo(c) >= 0 ? max : c;
    }

    public static String formatRemainingLabel(Duration remaining) {
        if (remaining == null || remaining.isZero() || remaining.isNegative()) {
            return "dưới 1 phút";
        }
        long seconds = remaining.getSeconds();
        if (seconds < 60) {
            return "dưới 1 phút";
        }
        long totalMinutes = Math.max(1L, Math.round(seconds / 60.0));
        if (totalMinutes < 60) {
            return "~" + totalMinutes + " phút";
        }
        long hours = totalMinutes / 60;
        long mins = totalMinutes % 60;
        if (mins == 0) {
            return "~" + hours + " giờ";
        }
        return "~" + hours + " giờ " + mins + " phút";
    }

    private static Duration positiveOrDefault(Duration candidate, Duration fallback) {
        if (candidate == null || candidate.isZero() || candidate.isNegative()) {
            return fallback;
        }
        return candidate;
    }
}
