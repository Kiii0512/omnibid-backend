package com.omnibid.service;

import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.SavedSearch;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OptionalEmailType;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.SavedSearchRepository;
import com.omnibid.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class SavedSearchMatcherService {

    private final TransactionTemplate requiresNewTx;
    private final AuctionRepository auctionRepository;
    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final SavedSearchRepository savedSearchRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final EmailPreferenceService emailPreferenceService;
    private final OptionalEmailDispatcher optionalEmailDispatcher;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public SavedSearchMatcherService(
            PlatformTransactionManager transactionManager,
            AuctionRepository auctionRepository,
            ProductRepository productRepository,
            CategoryRepository categoryRepository,
            SavedSearchRepository savedSearchRepository,
            UserRepository userRepository,
            NotificationService notificationService,
            EmailPreferenceService emailPreferenceService,
            OptionalEmailDispatcher optionalEmailDispatcher,
            AppProperties appProperties,
            Clock clock
    ) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewTx = template;
        this.auctionRepository = auctionRepository;
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.savedSearchRepository = savedSearchRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.emailPreferenceService = emailPreferenceService;
        this.optionalEmailDispatcher = optionalEmailDispatcher;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public SavedSearchMatcherService(
            TransactionTemplate requiresNewTx,
            AuctionRepository auctionRepository,
            ProductRepository productRepository,
            CategoryRepository categoryRepository,
            SavedSearchRepository savedSearchRepository,
            UserRepository userRepository,
            NotificationService notificationService,
            EmailPreferenceService emailPreferenceService,
            OptionalEmailDispatcher optionalEmailDispatcher,
            AppProperties appProperties,
            Clock clock
    ) {
        this.requiresNewTx = requiresNewTx;
        this.auctionRepository = auctionRepository;
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.savedSearchRepository = savedSearchRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.emailPreferenceService = emailPreferenceService;
        this.optionalEmailDispatcher = optionalEmailDispatcher;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public void matchPendingActiveAuctions() {
        Instant now = clock.instant();
        int batchSize = Math.max(1, appProperties.getScheduler().getBatchSize());
        List<Long> auctionIds = auctionRepository.findIdsPendingSavedSearchNotification(PageRequest.of(0, batchSize));
        for (Long auctionId : auctionIds) {
            try {
                requiresNewTx.executeWithoutResult(status -> matchOneAuction(auctionId, now));
            } catch (Exception ex) {
                log.error("Failed to match saved searches for auctionId={}", auctionId, ex);
            }
        }
    }

    public void matchOneAuction(Long auctionId, Instant now) {
        Auction auction = auctionRepository.findById(auctionId).orElse(null);
        if (auction == null
                || auction.getStatus() != AuctionStatus.ACTIVE
                || auction.getSavedSearchNotifiedAt() != null) {
            return;
        }

        Product product = productRepository.findById(auction.getProductId()).orElse(null);
        if (product == null || product.getStatus() == ProductStatus.HIDDEN) {
            return;
        }

        int claimed = auctionRepository.markSavedSearchNotifiedIfNull(auctionId, now);
        if (claimed != 1) {
            return;
        }

        List<SavedSearch> candidates = savedSearchRepository.findActiveCandidatesExcludingSeller(auction.getSellerId());
        if (candidates == null || candidates.isEmpty()) {
            return;
        }

        Long productCategoryId = product.getCategoryId();
        Long productParentCategoryId = productCategoryId != null
                ? categoryRepository.findById(productCategoryId).map(Category::getParentId).orElse(null)
                : null;

        Map<Long, SavedSearch> matchedByUser = new LinkedHashMap<>();
        for (SavedSearch search : candidates) {
            if (search.getUserId().equals(auction.getSellerId())) {
                continue;
            }
            if (matchedByUser.containsKey(search.getUserId())) {
                continue;
            }
            if (matches(search, auction, product, productCategoryId, productParentCategoryId)) {
                matchedByUser.put(search.getUserId(), search);
            }
        }

        if (matchedByUser.isEmpty()) {
            return;
        }

        Map<Long, User> users = userRepository.findAllById(matchedByUser.keySet()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        Map<Long, Boolean> emailEnabled = emailPreferenceService.isEnabledBatch(
                matchedByUser.keySet(), OptionalEmailType.SAVED_SEARCH_MATCH
        );

        for (Map.Entry<Long, SavedSearch> entry : matchedByUser.entrySet()) {
            Long userId = entry.getKey();
            SavedSearch search = entry.getValue();
            User recipient = users.get(userId);
            if (recipient == null
                    || recipient.getStatus() != UserStatus.ACTIVE
                    || recipient.getRole() == UserRole.ADMIN) {
                continue;
            }

            notificationService.notify(
                    userId,
                    NotificationType.SAVED_SEARCH_MATCH,
                    NotificationTemplates.savedSearchMatchTitle(search.getLabel()),
                    NotificationTemplates.savedSearchMatchContent(product.getTitle()),
                    "AUCTION",
                    auctionId
            );

            if (Boolean.TRUE.equals(emailEnabled.get(userId)) && optionalEmailDispatcher != null) {
                optionalEmailDispatcher.dispatchSavedSearchMatch(
                        recipient,
                        search.getLabel(),
                        auctionId,
                        product.getTitle(),
                        auction.getCurrentPrice(),
                        auction.getEndTime()
                );
            }
        }
    }

    static boolean matches(
            SavedSearch search,
            Auction auction,
            Product product,
            Long productCategoryId,
            Long productParentCategoryId
    ) {
        if (search.getQueryText() != null && !search.getQueryText().isBlank()) {
            String needle = search.getQueryText().trim().toLowerCase(Locale.ROOT);
            String title = product.getTitle() != null ? product.getTitle().toLowerCase(Locale.ROOT) : "";
            String customCat = product.getCustomCategoryName() != null
                    ? product.getCustomCategoryName().toLowerCase(Locale.ROOT)
                    : "";
            if (!title.contains(needle) && !customCat.contains(needle)) {
                return false;
            }
        }

        if (search.getCategoryId() != null) {
            Long targetCat = search.getCategoryId();
            boolean exactMatch = targetCat.equals(productCategoryId);
            boolean parentMatch = targetCat.equals(productParentCategoryId);
            if (!exactMatch && !parentMatch) {
                return false;
            }
        }

        BigDecimal price = auction.getCurrentPrice();
        if (search.getMinPrice() != null) {
            if (price == null || price.compareTo(search.getMinPrice()) < 0) {
                return false;
            }
        }
        if (search.getMaxPrice() != null) {
            if (price == null || price.compareTo(search.getMaxPrice()) > 0) {
                return false;
            }
        }

        return true;
    }
}
