package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.MaskingUtils;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.review.CreateReviewRequest;
import com.omnibid.dto.review.OrderReviewsResponse;
import com.omnibid.dto.review.ReviewResponse;
import com.omnibid.dto.review.ReviewSummaryPageResponse;
import com.omnibid.dto.review.UpdateReviewRequest;
import com.omnibid.entity.Order;
import com.omnibid.entity.Review;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ReviewRole;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.OrderAccessPolicy;
import com.omnibid.service.NotificationService;
import com.omnibid.service.OptionalEmailDispatcher;
import com.omnibid.service.ReputationCalculator;
import com.omnibid.service.ReviewService;
import com.omnibid.service.ShopService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ReviewServiceImpl implements ReviewService {

    private static final Set<String> REVIEW_SORT_FIELDS = Set.of("createdAt", "rating", "updatedAt");

    private final ReviewRepository reviewRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final ShopRepository shopRepository;
    private final OrderAccessPolicy orderAccessPolicy;
    private final ShopService shopService;
    private final NotificationService notificationService;
    private final OptionalEmailDispatcher optionalEmailDispatcher;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public ReviewServiceImpl(
            ReviewRepository reviewRepository,
            OrderRepository orderRepository,
            UserRepository userRepository,
            ShopRepository shopRepository,
            OrderAccessPolicy orderAccessPolicy,
            ShopService shopService,
            NotificationService notificationService,
            OptionalEmailDispatcher optionalEmailDispatcher,
            AppProperties appProperties,
            Clock clock
    ) {
        this.reviewRepository = reviewRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.shopRepository = shopRepository;
        this.orderAccessPolicy = orderAccessPolicy;
        this.shopService = shopService;
        this.notificationService = notificationService;
        this.optionalEmailDispatcher = optionalEmailDispatcher;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public ReviewServiceImpl(
            ReviewRepository reviewRepository,
            OrderRepository orderRepository,
            UserRepository userRepository,
            ShopRepository shopRepository,
            OrderAccessPolicy orderAccessPolicy,
            ShopService shopService,
            NotificationService notificationService,
            AppProperties appProperties,
            Clock clock
    ) {
        this(reviewRepository, orderRepository, userRepository, shopRepository, orderAccessPolicy,
                shopService, notificationService, null, appProperties, clock);
    }

    @Override
    @Transactional
    public ReviewResponse createReview(CurrentUser currentUser, Long orderId, CreateReviewRequest request) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn hàng"));

        Long callerId = currentUser.id();
        boolean isBuyer = callerId.equals(order.getBuyerId());
        boolean isSeller = callerId.equals(order.getSellerId());
        if (!isBuyer && !isSeller) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Bạn không có quyền đánh giá đơn hàng này");
        }

        if (order.getStatus() != OrderStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.REVIEW_ORDER_NOT_COMPLETED);
        }

        if (reviewRepository.existsByOrderIdAndReviewerId(orderId, callerId)) {
            throw new BusinessException(ErrorCode.REVIEW_ALREADY_EXISTS);
        }

        ReviewRole role = isBuyer ? ReviewRole.BUYER_TO_SELLER : ReviewRole.SELLER_TO_BUYER;
        Long revieweeId = isBuyer ? order.getSellerId() : order.getBuyerId();
        String comment = normalizeComment(request.comment());

        Review review = Review.builder()
                .orderId(orderId)
                .reviewerId(callerId)
                .revieweeId(revieweeId)
                .reviewRole(role)
                .rating(request.rating())
                .comment(comment)
                .isHidden(false)
                .build();

        Review saved;
        try {
            saved = reviewRepository.saveAndFlush(review);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.REVIEW_ALREADY_EXISTS);
        }

        recomputeStatsForRole(revieweeId, role);

        User reviewer = userRepository.findById(callerId).orElse(null);
        String reviewerName = reviewer != null ? reviewer.getFullName() : null;
        notificationService.notify(
                revieweeId,
                NotificationType.NEW_REVIEW,
                NotificationTemplates.newReviewTitle(saved.getRating()),
                NotificationTemplates.newReviewContent(orderId, saved.getRating(), reviewerName),
                "ORDER",
                orderId
        );

        if (optionalEmailDispatcher != null) {
            optionalEmailDispatcher.dispatchNewReview(
                    revieweeId, orderId, reviewerName, saved.getRating(), saved.getComment()
            );
        }

        return ReviewSummaryHelper.toReviewResponse(saved, reviewerName);
    }

    @Override
    @Transactional
    public ReviewResponse updateReview(CurrentUser currentUser, Long reviewId, UpdateReviewRequest request) {
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đánh giá"));

        if (!review.getReviewerId().equals(currentUser.id())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Bạn không có quyền chỉnh sửa đánh giá này");
        }
        if (review.isHidden()) {
            throw new BusinessException(ErrorCode.REVIEW_HIDDEN_NOT_EDITABLE);
        }
        if (review.getEditedAt() != null) {
            throw new BusinessException(ErrorCode.REVIEW_EDIT_LIMIT_EXCEEDED);
        }

        Instant now = clock.instant();
        int windowDays = Math.max(1, appProperties.getReputation().getReviewEditWindowDays());
        if (review.getCreatedAt() != null && now.isAfter(review.getCreatedAt().plus(Duration.ofDays(windowDays)))) {
            throw new BusinessException(ErrorCode.REVIEW_EDIT_WINDOW_EXPIRED);
        }

        review.setRating(request.rating());
        review.setComment(normalizeComment(request.comment()));
        review.setEditedAt(now);
        Review saved = reviewRepository.saveAndFlush(review);

        recomputeStatsForRole(saved.getRevieweeId(), saved.getReviewRole());

        String reviewerName = userRepository.findById(saved.getReviewerId()).map(User::getFullName).orElse(null);
        return ReviewSummaryHelper.toReviewResponse(saved, reviewerName);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderReviewsResponse getOrderReviews(CurrentUser currentUser, Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn hàng"));
        orderAccessPolicy.requireViewer(order, currentUser);

        List<Review> entities = reviewRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        Map<Long, User> reviewers = ReviewSummaryHelper.loadReviewers(userRepository, entities);
        List<ReviewResponse> mapped = entities.stream()
                .map(r -> {
                    User u = reviewers.get(r.getReviewerId());
                    return ReviewSummaryHelper.toReviewResponse(r, u != null ? u.getFullName() : null);
                })
                .toList();

        Long callerId = currentUser.id();
        ReviewResponse myReview = mapped.stream()
                .filter(r -> r.reviewerId().equals(callerId))
                .findFirst()
                .orElse(null);
        ReviewResponse counterpartyReview = mapped.stream()
                .filter(r -> !r.reviewerId().equals(callerId))
                .findFirst()
                .orElse(null);

        boolean isParticipant = callerId.equals(order.getBuyerId()) || callerId.equals(order.getSellerId());
        boolean canReview = isParticipant && order.getStatus() == OrderStatus.COMPLETED && myReview == null;

        return new OrderReviewsResponse(orderId, canReview, myReview, counterpartyReview, mapped);
    }

    @Override
    @Transactional(readOnly = true)
    public ReviewSummaryPageResponse getPublicUserReviews(Long userId, ReviewRole role, Pageable pageable) {
        SortWhitelist.validate(pageable, REVIEW_SORT_FIELDS);
        User user = userRepository.findById(userId)
                .filter(u -> !u.isBanned())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));

        ReviewRole effectiveRole = role != null ? role : ReviewRole.SELLER_TO_BUYER;
        Page<Review> reviewPage = reviewRepository.findByRevieweeIdAndReviewRoleAndIsHiddenFalse(
                userId, effectiveRole, pageable
        );

        Map<Integer, Long> breakdown = ReviewSummaryHelper.buildBreakdown(
                reviewRepository.countRatingBreakdown(userId, effectiveRole)
        );
        Map<Long, User> reviewers = ReviewSummaryHelper.loadReviewers(userRepository, reviewPage.getContent());

        PageResponse<ReviewResponse> mappedPage = PageResponse.from(reviewPage, r -> {
            User reviewer = reviewers.get(r.getReviewerId());
            return ReviewSummaryHelper.toReviewResponse(
                    r, MaskingUtils.maskName(reviewer != null ? reviewer.getFullName() : null)
            );
        });

        BigDecimal ratingAvg = ReviewSummaryHelper.ZERO_AVG;
        int ratingCount = 0;
        BigDecimal weightedScore = ReviewSummaryHelper.ZERO_WEIGHTED;
        if (effectiveRole == ReviewRole.SELLER_TO_BUYER) {
            ratingAvg = user.getBuyerRatingAvg() != null ? user.getBuyerRatingAvg() : ReviewSummaryHelper.ZERO_AVG;
            ratingCount = user.getBuyerRatingCount();
            weightedScore = user.getBuyerWeightedScore() != null
                    ? user.getBuyerWeightedScore() : ReviewSummaryHelper.ZERO_WEIGHTED;
        } else {
            Shop shop = shopRepository.findByOwnerId(userId).orElse(null);
            if (shop != null) {
                ratingAvg = shop.getRatingAvg() != null ? shop.getRatingAvg() : ReviewSummaryHelper.ZERO_AVG;
                ratingCount = shop.getRatingCount();
                weightedScore = shop.getWeightedScore() != null
                        ? shop.getWeightedScore() : ReviewSummaryHelper.ZERO_WEIGHTED;
            }
        }

        return new ReviewSummaryPageResponse(ratingAvg, ratingCount, weightedScore, breakdown, mappedPage);
    }

    @Override
    @Transactional
    public void recomputeStatsForRole(Long revieweeId, ReviewRole role) {
        if (role == ReviewRole.BUYER_TO_SELLER) {
            shopService.recomputeSellerStats(revieweeId);
            return;
        }
        ReviewSummaryHelper.AggregatedRating stats = ReviewSummaryHelper.extractStats(
                reviewRepository.aggregateRatingStats(revieweeId, ReviewRole.SELLER_TO_BUYER)
        );
        AppProperties.Reputation repProps = appProperties.getReputation();
        BigDecimal weighted = ReputationCalculator.computeWeightedScore(
                stats.avg(), stats.count(), repProps.getBayesianMinVotes(), repProps.getBayesianPrior()
        );
        userRepository.updateBuyerRatingStats(revieweeId, stats.avg(), stats.count(), weighted);
    }

    private String normalizeComment(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }
}
