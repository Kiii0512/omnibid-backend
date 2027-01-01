package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OptionalEmailType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.BidRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserAuctionViewRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.WatchlistRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
public class AuctionAlertService {

    private static final Duration VIEWER_LOOKBACK = Duration.ofDays(3);
    private static final Duration PENDING_WINNER_EMAIL_WINDOW = Duration.ofHours(24);

    private final TransactionTemplate requiresNewTx;
    private final AuctionRepository auctionRepository;
    private final BidRepository bidRepository;
    private final UserAuctionViewRepository userAuctionViewRepository;
    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final WatchlistRepository watchlistRepository;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final OptionalEmailDispatcher optionalEmailDispatcher;
    private final AfterCommitExecutor afterCommitExecutor;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public AuctionAlertService(
            PlatformTransactionManager transactionManager,
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            UserAuctionViewRepository userAuctionViewRepository,
            OrderRepository orderRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            WatchlistRepository watchlistRepository,
            NotificationService notificationService,
            EmailService emailService,
            OptionalEmailDispatcher optionalEmailDispatcher,
            AfterCommitExecutor afterCommitExecutor,
            AppProperties appProperties,
            Clock clock
    ) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewTx = template;
        this.auctionRepository = auctionRepository;
        this.bidRepository = bidRepository;
        this.userAuctionViewRepository = userAuctionViewRepository;
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
        this.watchlistRepository = watchlistRepository;
        this.notificationService = notificationService;
        this.emailService = emailService;
        this.optionalEmailDispatcher = optionalEmailDispatcher;
        this.afterCommitExecutor = afterCommitExecutor;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public AuctionAlertService(
            TransactionTemplate requiresNewTx,
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            UserAuctionViewRepository userAuctionViewRepository,
            OrderRepository orderRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            NotificationService notificationService,
            EmailService emailService,
            AppProperties appProperties,
            Clock clock
    ) {
        this(requiresNewTx, auctionRepository, bidRepository, userAuctionViewRepository, orderRepository,
                productRepository, userRepository, null, notificationService, emailService,
                null, new AfterCommitExecutor(), appProperties, clock);
    }

    public AuctionAlertService(
            TransactionTemplate requiresNewTx,
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            UserAuctionViewRepository userAuctionViewRepository,
            OrderRepository orderRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            WatchlistRepository watchlistRepository,
            NotificationService notificationService,
            EmailService emailService,
            AfterCommitExecutor afterCommitExecutor,
            AppProperties appProperties,
            Clock clock
    ) {
        this(requiresNewTx, auctionRepository, bidRepository, userAuctionViewRepository, orderRepository,
                productRepository, userRepository, watchlistRepository, notificationService, emailService,
                null, afterCommitExecutor, appProperties, clock);
    }

    public AuctionAlertService(
            TransactionTemplate requiresNewTx,
            AuctionRepository auctionRepository,
            BidRepository bidRepository,
            UserAuctionViewRepository userAuctionViewRepository,
            OrderRepository orderRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            WatchlistRepository watchlistRepository,
            NotificationService notificationService,
            EmailService emailService,
            OptionalEmailDispatcher optionalEmailDispatcher,
            AfterCommitExecutor afterCommitExecutor,
            AppProperties appProperties,
            Clock clock
    ) {
        this.requiresNewTx = requiresNewTx;
        this.auctionRepository = auctionRepository;
        this.bidRepository = bidRepository;
        this.userAuctionViewRepository = userAuctionViewRepository;
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
        this.watchlistRepository = watchlistRepository;
        this.notificationService = notificationService;
        this.emailService = emailService;
        this.optionalEmailDispatcher = optionalEmailDispatcher;
        this.afterCommitExecutor = afterCommitExecutor;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public void notifyEndingSoonAuctions() {
        Instant now = clock.instant();
        Duration window = appProperties.getAuction().getEndingSoonMinutes();
        if (window == null || window.isZero() || window.isNegative()) {
            window = Duration.ofMinutes(30);
        }
        Instant cutoff = now.plus(window);
        int batchSize = Math.max(1, appProperties.getScheduler().getBatchSize());

        List<Long> auctionIds = auctionRepository.findIdsPendingEndingSoonNotification(
                now, cutoff, PageRequest.of(0, batchSize)
        );
        for (Long auctionId : auctionIds) {
            try {
                requiresNewTx.executeWithoutResult(status -> notifyEndingSoonOne(auctionId, now, cutoff));
            } catch (Exception ex) {
                log.error("Failed to send ending-soon alert for auctionId={}", auctionId, ex);
            }
        }
    }

    public void notifyEndingSoonOne(Long auctionId, Instant now, Instant cutoff) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null
                || auction.getStatus() != AuctionStatus.ACTIVE
                || auction.getEndingSoonNotifiedAt() != null
                || !auction.getEndTime().isAfter(now)
                || auction.getEndTime().isAfter(cutoff)) {
            return;
        }

        Set<Long> candidateIds = new LinkedHashSet<>();
        List<Long> bidderIds = bidRepository.findDistinctBidderIdsByAuctionId(auctionId);
        if (bidderIds != null) {
            candidateIds.addAll(bidderIds);
        }
        List<Long> viewerIds = userAuctionViewRepository.findDistinctUserIdsByAuctionIdAndLastViewedAtGreaterThanEqual(
                auctionId, now.minus(VIEWER_LOOKBACK)
        );
        if (viewerIds != null) {
            candidateIds.addAll(viewerIds);
        }
        if (watchlistRepository != null) {
            List<Long> watcherIds = watchlistRepository.findDistinctUserIdsByAuctionId(auctionId);
            if (watcherIds != null) {
                candidateIds.addAll(watcherIds);
            }
        }
        candidateIds.remove(auction.getSellerId());

        if (!candidateIds.isEmpty()) {
            String productTitle = productRepository.findById(auction.getProductId())
                    .map(Product::getTitle)
                    .orElse(null);
            String title = NotificationTemplates.auctionEndingSoonTitle(productTitle);
            String content = NotificationTemplates.auctionEndingSoonContent(auctionId, productTitle, auction.getEndTime());

            for (User recipient : userRepository.findAllById(candidateIds)) {
                if (recipient.getStatus() == UserStatus.ACTIVE && recipient.getRole() != UserRole.ADMIN) {
                    notificationService.notify(
                            recipient.getId(),
                            NotificationType.AUCTION_ENDING_SOON,
                            title,
                            content,
                            "AUCTION",
                            auctionId
                    );
                }
            }
        }

        auction.setEndingSoonNotifiedAt(now);
        auctionRepository.save(auction);
    }

    public void notifyOpeningSoonWatchers() {
        if (watchlistRepository == null) {
            return;
        }
        Instant now = clock.instant();
        Duration window = appProperties.getAuction().getOpeningSoonMinutes();
        if (window == null || window.isZero() || window.isNegative()) {
            window = Duration.ofMinutes(15);
        }
        Instant cutoff = now.plus(window);
        int batchSize = Math.max(1, appProperties.getScheduler().getBatchSize());

        List<Long> auctionIds = auctionRepository.findIdsPendingOpeningSoonNotification(
                now, cutoff, PageRequest.of(0, batchSize)
        );
        for (Long auctionId : auctionIds) {
            try {
                requiresNewTx.executeWithoutResult(status -> notifyOpeningSoonOne(auctionId, now, cutoff));
            } catch (Exception ex) {
                log.error("Failed to send opening-soon alert for auctionId={}", auctionId, ex);
            }
        }
    }

    public void notifyOpeningSoonOne(Long auctionId, Instant now, Instant cutoff) {
        if (watchlistRepository == null) {
            return;
        }
        Auction auction = auctionRepository.findById(auctionId).orElse(null);
        if (auction == null
                || auction.getStatus() != AuctionStatus.SCHEDULED
                || auction.getOpeningSoonNotifiedAt() != null
                || !auction.getStartTime().isAfter(now)
                || auction.getStartTime().isAfter(cutoff)) {
            return;
        }

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        if (product != null && product.getStatus() == ProductStatus.HIDDEN) {
            return;
        }

        List<Long> watcherIds = watchlistRepository.findDistinctUserIdsByAuctionId(auctionId);
        Set<Long> candidateIds = new LinkedHashSet<>();
        if (watcherIds != null) {
            candidateIds.addAll(watcherIds);
        }
        candidateIds.remove(auction.getSellerId());
        if (candidateIds.isEmpty()) {
            return;
        }

        int claimed = auctionRepository.markOpeningSoonNotifiedIfNull(auctionId, now);
        if (claimed != 1) {
            return;
        }

        String productTitle = product != null ? product.getTitle() : null;
        String title = NotificationTemplates.watchlistStartingSoonTitle(productTitle);
        String content = NotificationTemplates.watchlistStartingSoonContent(auctionId, productTitle, auction.getStartTime());

        List<User> activeWatchers = new ArrayList<>();
        for (User recipient : userRepository.findAllById(candidateIds)) {
            if (recipient.getStatus() == UserStatus.ACTIVE && recipient.getRole() != UserRole.ADMIN) {
                activeWatchers.add(recipient);
                notificationService.notify(
                        recipient.getId(), NotificationType.WATCHLIST_STARTING_SOON,
                        title, content, "AUCTION", auctionId
                );
            }
        }
        if (optionalEmailDispatcher != null && !activeWatchers.isEmpty()) {
            optionalEmailDispatcher.dispatchWatchlistOpeningSoon(
                    activeWatchers, auctionId, productTitle, auction.getStartPrice(), auction.getStartTime()
            );
        }
    }

    public void dispatchWinnerPaymentEmail(Long orderId) {
        if (orderId == null) {
            return;
        }
        try {
            Order order = orderRepository.findById(orderId).orElse(null);
            if (order == null
                    || order.getStatus() != OrderStatus.PENDING_PAYMENT
                    || order.getWinnerEmailSentAt() != null) {
                return;
            }
            User winner = userRepository.findById(order.getBuyerId()).orElse(null);
            if (winner == null || winner.isBanned() || winner.getEmail() == null || winner.getEmail().isBlank()) {
                return;
            }
            String productTitle = productRepository.findById(order.getProductId())
                    .map(Product::getTitle)
                    .orElse("Sản phẩm đấu giá");

            String paymentUrl = buildOrderPaymentUrl(order.getId());
            int maxWarnings = Math.max(1, appProperties.getModeration().getMaxWarningsBeforeBan());
            EmailService.WinnerPaymentEmailPayload payload = new EmailService.WinnerPaymentEmailPayload(
                    winner.getEmail(),
                    winner.getFullName(),
                    productTitle,
                    order.getFinalPrice(),
                    order.getId(),
                    order.getPaymentDeadline(),
                    paymentUrl,
                    maxWarnings
            );

            boolean sent = emailService.sendWinnerPaymentEmail(payload);
            if (sent) {
                Instant sentAt = clock.instant();
                requiresNewTx.executeWithoutResult(status ->
                        orderRepository.markWinnerEmailSentIfNull(order.getId(), sentAt));
            }
        } catch (Exception ex) {
            log.warn("Winner payment email dispatch failed for orderId={}: {}", orderId, ex.getMessage());
        }
    }

    public void dispatchPendingWinnerEmails() {
        Instant now = clock.instant();
        int batchSize = Math.max(1, appProperties.getScheduler().getBatchSize());
        List<Long> pendingOrderIds = orderRepository.findIdsPendingWinnerEmail(
                now.minus(PENDING_WINNER_EMAIL_WINDOW), now, PageRequest.of(0, batchSize)
        );
        for (Long orderId : pendingOrderIds) {
            dispatchWinnerPaymentEmail(orderId);
        }
    }

    public void notifyLeadersEndingSoon() {
        Instant now = clock.instant();
        AppProperties.Auction auctionProps = appProperties.getAuction();
        Duration shortLead = auctionProps.getLeaderEmailShortLeadMinutes();
        Duration mediumLead = auctionProps.getLeaderEmailMediumLeadMinutes();
        Duration longLead = auctionProps.getLeaderEmailLongLeadMinutes();
        Duration maxLead = LeaderEndingSoonPolicy.maxLeadTime(shortLead, mediumLead, longLead);
        Instant cutoff = now.plus(maxLead);
        int batchSize = Math.max(1, appProperties.getScheduler().getBatchSize());

        List<Long> candidateIds = auctionRepository.findIdsPendingLeaderEndingSoonEmail(
                now, cutoff, PageRequest.of(0, batchSize)
        );
        for (Long auctionId : candidateIds) {
            try {
                requiresNewTx.executeWithoutResult(status ->
                        notifyLeaderEndingSoonOne(auctionId, now, shortLead, mediumLead, longLead));
            } catch (Exception ex) {
                log.error("Failed to process leader ending-soon email for auctionId={}", auctionId, ex);
            }
        }
    }

    public void notifyLeaderEndingSoonOne(
            Long auctionId,
            Instant now,
            Duration shortLead,
            Duration mediumLead,
            Duration longLead
    ) {
        Auction auction = auctionRepository.findById(auctionId).orElse(null);
        if (auction == null
                || auction.getStatus() != AuctionStatus.ACTIVE
                || auction.getLeaderEndingSoonEmailSentAt() != null) {
            return;
        }
        if (!LeaderEndingSoonPolicy.isEligible(
                auction.getStartTime(), auction.getEndTime(), now, shortLead, mediumLead, longLead)) {
            return;
        }

        // No bids yet -> skip without setting flag so a subsequent bid still gets notified
        if (auction.getHighestBidderId() == null || auction.getBidCount() == null || auction.getBidCount() <= 0) {
            return;
        }

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        if (product != null && product.getStatus() == ProductStatus.HIDDEN) {
            return;
        }

        User leader = userRepository.findById(auction.getHighestBidderId()).orElse(null);
        if (leader == null || leader.isBanned() || leader.getEmail() == null || leader.getEmail().isBlank()) {
            return;
        }

        int claimed = auctionRepository.markLeaderEndingSoonEmailSentIfNull(auction.getId(), now);
        if (claimed != 1) {
            return;
        }
        if (optionalEmailDispatcher != null
                && !optionalEmailDispatcher.isEnabled(leader.getId(), OptionalEmailType.LEADER_ENDING_SOON)) {
            return;
        }

        String productTitle = product != null ? product.getTitle() : "Sản phẩm đấu giá";
        String remainingLabel = LeaderEndingSoonPolicy.formatRemainingLabel(Duration.between(now, auction.getEndTime()));
        EmailService.LeaderEndingSoonEmailPayload payload = new EmailService.LeaderEndingSoonEmailPayload(
                leader.getEmail(), leader.getFullName(), auction.getId(), productTitle,
                auction.getCurrentPrice(), auction.getEndTime(), remainingLabel,
                normalizeFrontendUrl() + "/auctions/" + auction.getId()
        );

        afterCommitExecutor.runAfterCommit(() -> dispatchLeaderEndingSoonEmailSafely(payload));
    }

    private void dispatchLeaderEndingSoonEmailSafely(EmailService.LeaderEndingSoonEmailPayload payload) {
        try {
            emailService.sendLeaderEndingSoonEmail(payload);
        } catch (Exception ex) {
            log.warn("Leader ending-soon email dispatch failed for auctionId={}: {}",
                    payload.auctionId(), ex.getMessage());
        }
    }

    private String buildOrderPaymentUrl(Long orderId) {
        return normalizeFrontendUrl() + "/orders/" + orderId;
    }

    private String normalizeFrontendUrl() {
        String base = appProperties.getFrontendUrl();
        if (base == null || base.isBlank()) {
            base = "http://localhost:3000";
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base.trim();
    }
}
