package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.User;
import com.omnibid.enums.OptionalEmailType;
import com.omnibid.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class OptionalEmailDispatcher {

    private final EmailPreferenceService emailPreferenceService;
    private final EmailService emailService;
    private final UserRepository userRepository;
    private final AfterCommitExecutor afterCommitExecutor;
    private final AppProperties appProperties;

    public boolean isEnabled(Long userId, OptionalEmailType type) {
        return emailPreferenceService.isEnabled(userId, type);
    }

    public void dispatchWatchlistOpeningSoon(
            List<User> recipients,
            Long auctionId,
            String productTitle,
            BigDecimal startPrice,
            Instant startTime
    ) {
        if (recipients == null || recipients.isEmpty()) {
            return;
        }
        List<Long> ids = recipients.stream().map(User::getId).toList();
        Map<Long, Boolean> enabledMap = emailPreferenceService.isEnabledBatch(ids, OptionalEmailType.WATCHLIST_OPENING_SOON);
        String auctionUrl = normalizeFrontendUrl() + "/auctions/" + auctionId;

        for (User recipient : recipients) {
            if (!hasUsableEmail(recipient) || !Boolean.TRUE.equals(enabledMap.get(recipient.getId()))) {
                continue;
            }
            EmailService.WatchlistOpeningSoonEmailPayload payload = new EmailService.WatchlistOpeningSoonEmailPayload(
                    recipient.getEmail(),
                    recipient.getFullName(),
                    auctionId,
                    productTitle,
                    startPrice,
                    startTime,
                    auctionUrl
            );
            afterCommitExecutor.runAfterCommit(() -> {
                try {
                    emailService.sendWatchlistOpeningSoonEmail(payload);
                } catch (Exception ex) {
                    log.warn("Watchlist opening-soon email failed for auctionId={} userId={}: {}",
                            auctionId, recipient.getId(), ex.getMessage());
                }
            });
        }
    }

    public void dispatchNewReview(
            Long revieweeId,
            Long orderId,
            String reviewerName,
            int rating,
            String comment
    ) {
        if (revieweeId == null || !emailPreferenceService.isEnabled(revieweeId, OptionalEmailType.NEW_REVIEW)) {
            return;
        }
        User reviewee = userRepository.findById(revieweeId).orElse(null);
        if (!hasUsableEmail(reviewee)) {
            return;
        }
        EmailService.NewReviewEmailPayload payload = new EmailService.NewReviewEmailPayload(
                reviewee.getEmail(),
                reviewee.getFullName(),
                orderId,
                reviewerName,
                rating,
                comment,
                normalizeFrontendUrl() + "/orders/" + orderId
        );
        afterCommitExecutor.runAfterCommit(() -> {
            try {
                emailService.sendNewReviewEmail(payload);
            } catch (Exception ex) {
                log.warn("New review email failed for orderId={} userId={}: {}",
                        orderId, revieweeId, ex.getMessage());
            }
        });
    }

    public void dispatchSavedSearchMatch(
            User recipient,
            String searchLabel,
            Long auctionId,
            String productTitle,
            BigDecimal currentPrice,
            Instant endTime
    ) {
        if (!hasUsableEmail(recipient)) {
            return;
        }
        EmailService.SavedSearchMatchEmailPayload payload = new EmailService.SavedSearchMatchEmailPayload(
                recipient.getEmail(),
                recipient.getFullName(),
                searchLabel,
                auctionId,
                productTitle,
                currentPrice,
                endTime,
                normalizeFrontendUrl() + "/auctions/" + auctionId
        );
        afterCommitExecutor.runAfterCommit(() -> {
            try {
                emailService.sendSavedSearchMatchEmail(payload);
            } catch (Exception ex) {
                log.warn("Saved search match email failed for auctionId={} userId={}: {}",
                        auctionId, recipient.getId(), ex.getMessage());
            }
        });
    }

    private boolean hasUsableEmail(User user) {
        return user != null && !user.isBanned() && user.getEmail() != null && !user.getEmail().isBlank();
    }

    private String normalizeFrontendUrl() {
        String base = appProperties.getFrontendUrl();
        if (base == null || base.isBlank()) {
            base = "http://localhost:3000";
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base.trim();
    }
}
