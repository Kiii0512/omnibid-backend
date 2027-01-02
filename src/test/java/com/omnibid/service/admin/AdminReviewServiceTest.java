package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.admin.AdminReviewItemResponse;
import com.omnibid.entity.Review;
import com.omnibid.entity.User;
import com.omnibid.enums.ReviewRole;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.ReviewService;
import com.omnibid.service.admin.impl.AdminReviewServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminReviewServiceTest {

    @Mock private ReviewRepository reviewRepository;
    @Mock private UserRepository userRepository;
    @Mock private ReviewService reviewService;
    @Mock private AdminAuditService adminAuditService;

    private AdminReviewServiceImpl service;
    private CurrentUser admin;

    @BeforeEach
    void setUp() {
        service = new AdminReviewServiceImpl(reviewRepository, userRepository, reviewService, adminAuditService);
        admin = new CurrentUser(99L, true);
    }

    @Test
    @DisplayName("hideReview & restoreReview (BUYER_TO_SELLER): recompute uy tín shop và ghi audit log")
    void hideAndRestore_BuyerToSeller_RecomputesSellerStatsAndAudits() {
        Review rev = Review.builder()
                .id(10L).orderId(100L).reviewerId(1L).revieweeId(2L)
                .reviewRole(ReviewRole.BUYER_TO_SELLER).rating(1).comment("Spam link")
                .isHidden(false).build();
        when(reviewRepository.findById(10L)).thenReturn(Optional.of(rev));
        when(reviewRepository.saveAndFlush(any(Review.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(1L).fullName("Buyer A").build(),
                User.builder().id(2L).fullName("Seller B").build()
        ));

        AdminReviewItemResponse hidden = service.hideReview(admin, 10L, "Ngôn từ xúc phạm");
        assertThat(hidden.isHidden()).isTrue();
        assertThat(hidden.hiddenReason()).isEqualTo("Ngôn từ xúc phạm");
        verify(reviewService, times(1)).recomputeStatsForRole(2L, ReviewRole.BUYER_TO_SELLER);
        verify(adminAuditService).record(99L, "REVIEW_HIDE", "REVIEW", 10L, "Ngôn từ xúc phạm");

        // Repeat hide -> 409 REVIEW_ALREADY_HIDDEN
        assertThatThrownBy(() -> service.hideReview(admin, 10L, "Lý do khác"))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.REVIEW_ALREADY_HIDDEN);

        AdminReviewItemResponse restored = service.restoreReview(admin, 10L, "Khiếu nại hợp lệ");
        assertThat(restored.isHidden()).isFalse();
        assertThat(restored.hiddenReason()).isNull();
        verify(reviewService, times(2)).recomputeStatsForRole(2L, ReviewRole.BUYER_TO_SELLER);
        verify(adminAuditService).record(99L, "REVIEW_RESTORE", "REVIEW", 10L, "Khiếu nại hợp lệ");

        // Repeat restore -> 409 REVIEW_NOT_HIDDEN
        assertThatThrownBy(() -> service.restoreReview(admin, 10L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.REVIEW_NOT_HIDDEN);
    }

    @Test
    @DisplayName("hideReview (SELLER_TO_BUYER): recompute uy tín buyer trên bảng users")
    void hide_SellerToBuyer_RecomputesBuyerStats() {
        Review rev = Review.builder()
                .id(11L).orderId(101L).reviewerId(2L).revieweeId(1L)
                .reviewRole(ReviewRole.SELLER_TO_BUYER).rating(1).comment("Bôi nhọ")
                .isHidden(false).build();
        when(reviewRepository.findById(11L)).thenReturn(Optional.of(rev));
        when(reviewRepository.saveAndFlush(any(Review.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(1L).fullName("Buyer A").build(),
                User.builder().id(2L).fullName("Seller B").build()
        ));

        service.hideReview(admin, 11L, "Đánh giá không đúng sự thật");

        verify(reviewService, times(1)).recomputeStatsForRole(1L, ReviewRole.SELLER_TO_BUYER);
        verify(adminAuditService).record(99L, "REVIEW_HIDE", "REVIEW", 11L, "Đánh giá không đúng sự thật");
    }
}
