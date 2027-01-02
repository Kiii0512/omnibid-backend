package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.admin.AdminReviewItemResponse;
import com.omnibid.entity.Review;
import com.omnibid.entity.User;
import com.omnibid.enums.ReviewRole;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.ReviewService;
import com.omnibid.service.admin.AdminAuditService;
import com.omnibid.service.admin.AdminReviewService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminReviewServiceImpl implements AdminReviewService {

    private static final Set<String> REVIEW_SORT_FIELDS = Set.of("createdAt", "id", "rating", "updatedAt");

    private final ReviewRepository reviewRepository;
    private final UserRepository userRepository;
    private final ReviewService reviewService;
    private final AdminAuditService adminAuditService;

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminReviewItemResponse> getReviews(
            CurrentUser admin,
            ReviewRole role,
            Boolean isHidden,
            Integer rating,
            String keyword,
            Long orderId,
            Long revieweeId,
            Pageable pageable
    ) {
        AdminServiceSupport.requireAdmin(admin);
        SortWhitelist.validate(pageable, REVIEW_SORT_FIELDS);

        String escaped = AdminServiceSupport.normalizeKeyword(keyword);
        Page<Review> page = reviewRepository.findAdminReviews(
                role, isHidden, rating, orderId, revieweeId, escaped, pageable
        );
        List<Review> content = page.getContent();
        if (content.isEmpty()) {
            return PageResponse.from(page, r -> null);
        }

        Set<Long> userIds = new HashSet<>();
        for (Review r : content) {
            userIds.add(r.getReviewerId());
            userIds.add(r.getRevieweeId());
        }
        Map<Long, User> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        return PageResponse.from(page, r -> toResponse(r, users));
    }

    @Override
    @Transactional
    public AdminReviewItemResponse hideReview(CurrentUser admin, Long reviewId, String reason) {
        AdminServiceSupport.requireAdmin(admin);
        String trimmed = reason != null ? reason.trim() : "";
        if (trimmed.length() < 5 || trimmed.length() > 500) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Lý do ẩn đánh giá phải từ 5 đến 500 ký tự",
                    Map.of("fields", Map.of("reason", "Lý do ẩn đánh giá phải từ 5 đến 500 ký tự"))
            );
        }

        Review review = loadReview(reviewId);
        if (review.isHidden()) {
            throw new BusinessException(ErrorCode.REVIEW_ALREADY_HIDDEN);
        }

        review.setHidden(true);
        review.setHiddenReason(trimmed);
        Review saved = reviewRepository.saveAndFlush(review);

        reviewService.recomputeStatsForRole(saved.getRevieweeId(), saved.getReviewRole());
        adminAuditService.record(admin.id(), "REVIEW_HIDE", "REVIEW", saved.getId(), trimmed);

        log.info("Admin {} action=REVIEW_HIDE target=REVIEW:{} reason={}", admin.id(), reviewId, trimmed);
        return toSingleResponse(saved);
    }

    @Override
    @Transactional
    public AdminReviewItemResponse restoreReview(CurrentUser admin, Long reviewId, String note) {
        AdminServiceSupport.requireAdmin(admin);
        Review review = loadReview(reviewId);
        if (!review.isHidden()) {
            throw new BusinessException(ErrorCode.REVIEW_NOT_HIDDEN);
        }

        review.setHidden(false);
        review.setHiddenReason(null);
        Review saved = reviewRepository.saveAndFlush(review);

        reviewService.recomputeStatsForRole(saved.getRevieweeId(), saved.getReviewRole());

        String trimmedNote = (note != null && !note.isBlank()) ? note.trim() : null;
        adminAuditService.record(admin.id(), "REVIEW_RESTORE", "REVIEW", saved.getId(), trimmedNote);

        log.info("Admin {} action=REVIEW_RESTORE target=REVIEW:{} note={}", admin.id(), reviewId, trimmedNote);
        return toSingleResponse(saved);
    }

    private Review loadReview(Long reviewId) {
        return reviewRepository.findById(reviewId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đánh giá"));
    }

    private AdminReviewItemResponse toSingleResponse(Review r) {
        Map<Long, User> users = userRepository.findAllById(Set.of(r.getReviewerId(), r.getRevieweeId())).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        return toResponse(r, users);
    }

    private AdminReviewItemResponse toResponse(Review r, Map<Long, User> users) {
        User reviewer = users.get(r.getReviewerId());
        User reviewee = users.get(r.getRevieweeId());
        return new AdminReviewItemResponse(
                r.getId(),
                r.getOrderId(),
                r.getReviewerId(),
                reviewer != null ? reviewer.getFullName() : null,
                r.getRevieweeId(),
                reviewee != null ? reviewee.getFullName() : null,
                r.getReviewRole(),
                r.getRating(),
                r.getComment(),
                r.getEditedAt(),
                r.isHidden(),
                r.getHiddenReason(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }
}
