package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.review.CreateReviewRequest;
import com.omnibid.dto.review.OrderReviewsResponse;
import com.omnibid.dto.review.ReviewResponse;
import com.omnibid.dto.review.UpdateReviewRequest;
import com.omnibid.entity.Order;
import com.omnibid.entity.Review;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ReviewRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.OrderAccessPolicy;
import com.omnibid.service.impl.ReviewServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-10T10:00:00Z");

    @Mock private ReviewRepository reviewRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private UserRepository userRepository;
    @Mock private ShopRepository shopRepository;
    @Mock private ShopService shopService;
    @Mock private NotificationService notificationService;

    private ReviewServiceImpl reviewService;
    private CurrentUser buyer;
    private CurrentUser seller;
    private CurrentUser outsider;

    @BeforeEach
    void setUp() {
        reviewService = new ReviewServiceImpl(
                reviewRepository,
                orderRepository,
                userRepository,
                shopRepository,
                new OrderAccessPolicy(),
                shopService,
                notificationService,
                new AppProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        buyer = new CurrentUser(10L, false);
        seller = new CurrentUser(20L, false);
        outsider = new CurrentUser(30L, false);
    }

    @Test
    @DisplayName("createReview: từ chối khi đơn chưa COMPLETED hoặc người gọi không tham gia đơn")
    void createReview_ValidatesStatusAndParticipant() {
        Order shippingOrder = Order.builder()
                .id(1L).buyerId(10L).sellerId(20L).status(OrderStatus.SHIPPING).build();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(shippingOrder));

        assertThatThrownBy(() -> reviewService.createReview(buyer, 1L, new CreateReviewRequest(5, "Good")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.REVIEW_ORDER_NOT_COMPLETED);

        assertThatThrownBy(() -> reviewService.createReview(outsider, 1L, new CreateReviewRequest(5, "Good")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("createReview: buyer đánh giá seller -> recompute shop stats + gửi NEW_REVIEW notification")
    void createReview_BuyerToSeller_RecomputesShopAndNotifies() {
        Order completed = Order.builder()
                .id(2L).buyerId(10L).sellerId(20L).status(OrderStatus.COMPLETED).build();
        when(orderRepository.findById(2L)).thenReturn(Optional.of(completed));
        when(reviewRepository.existsByOrderIdAndReviewerId(2L, 10L)).thenReturn(false);
        when(reviewRepository.saveAndFlush(any(Review.class))).thenAnswer(inv -> {
            Review r = inv.getArgument(0);
            r.setId(55L);
            r.setCreatedAt(NOW);
            return r;
        });
        when(userRepository.findById(10L)).thenReturn(Optional.of(
                User.builder().id(10L).fullName("Nguyễn Người Mua").status(UserStatus.ACTIVE).build()
        ));

        ReviewResponse res = reviewService.createReview(buyer, 2L, new CreateReviewRequest(5, "Đóng gói kỹ"));

        assertThat(res.reviewRole()).isEqualTo(ReviewRole.BUYER_TO_SELLER);
        assertThat(res.revieweeId()).isEqualTo(20L);
        assertThat(res.rating()).isEqualTo(5);
        verify(shopService).recomputeSellerStats(20L);
        verify(userRepository, never()).updateBuyerRatingStats(any(), any(), anyInt(), any());
        verify(notificationService).notify(
                eq(20L), eq(NotificationType.NEW_REVIEW), anyString(), anyString(), eq("ORDER"), eq(2L)
        );
    }

    @Test
    @DisplayName("createReview: seller đánh giá buyer -> cập nhật buyer rating stats không khóa bảng users")
    void createReview_SellerToBuyer_UpdatesBuyerStats() {
        Order completed = Order.builder()
                .id(3L).buyerId(10L).sellerId(20L).status(OrderStatus.COMPLETED).build();
        when(orderRepository.findById(3L)).thenReturn(Optional.of(completed));
        when(reviewRepository.existsByOrderIdAndReviewerId(3L, 20L)).thenReturn(false);
        when(reviewRepository.saveAndFlush(any(Review.class))).thenAnswer(inv -> {
            Review r = inv.getArgument(0);
            r.setId(56L);
            r.setCreatedAt(NOW);
            return r;
        });
        when(reviewRepository.aggregateRatingStats(10L, ReviewRole.SELLER_TO_BUYER))
                .thenReturn(List.<Object[]>of(new Object[]{5L, 5.0}));
        when(userRepository.findById(20L)).thenReturn(Optional.of(
                User.builder().id(20L).fullName("Trần Người Bán").status(UserStatus.ACTIVE).build()
        ));

        ReviewResponse res = reviewService.createReview(seller, 3L, new CreateReviewRequest(5, "Thanh toán nhanh"));

        assertThat(res.reviewRole()).isEqualTo(ReviewRole.SELLER_TO_BUYER);
        verify(userRepository).updateBuyerRatingStats(
                eq(10L), eq(new BigDecimal("5.00")), eq(5), eq(new BigDecimal("4.500"))
        );
        verify(shopService, never()).recomputeSellerStats(any());
    }

    @Test
    @DisplayName("createReview: từ chối đánh giá trùng lặp trên cùng đơn")
    void createReview_Duplicate_Throws() {
        Order completed = Order.builder()
                .id(4L).buyerId(10L).sellerId(20L).status(OrderStatus.COMPLETED).build();
        when(orderRepository.findById(4L)).thenReturn(Optional.of(completed));
        when(reviewRepository.existsByOrderIdAndReviewerId(4L, 10L)).thenReturn(true);

        assertThatThrownBy(() -> reviewService.createReview(buyer, 4L, new CreateReviewRequest(4, "Ok")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.REVIEW_ALREADY_EXISTS);
    }

    @Test
    @DisplayName("updateReview: cho phép sửa 1 lần trong 7 ngày, chặn lần 2, quá hạn và đánh giá bị ẩn")
    void updateReview_EnforcesLimitWindowAndHiddenRules() {
        Review editable = Review.builder()
                .id(70L).orderId(5L).reviewerId(10L).revieweeId(20L)
                .reviewRole(ReviewRole.BUYER_TO_SELLER).rating(4).comment("Old")
                .isHidden(false).createdAt(NOW.minus(Duration.ofDays(2)))
                .build();
        when(reviewRepository.findById(70L)).thenReturn(Optional.of(editable));
        when(reviewRepository.saveAndFlush(any(Review.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(10L)).thenReturn(Optional.of(
                User.builder().id(10L).fullName("Buyer").build()
        ));

        ReviewResponse updated = reviewService.updateReview(buyer, 70L, new UpdateReviewRequest(5, "Updated"));
        assertThat(updated.rating()).isEqualTo(5);
        assertThat(updated.editedAt()).isEqualTo(NOW);
        verify(shopService).recomputeSellerStats(20L);

        // 2nd edit rejected
        assertThatThrownBy(() -> reviewService.updateReview(buyer, 70L, new UpdateReviewRequest(3, "Again")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.REVIEW_EDIT_LIMIT_EXCEEDED);

        // Expired edit rejected
        Review expired = Review.builder()
                .id(71L).orderId(5L).reviewerId(10L).revieweeId(20L)
                .reviewRole(ReviewRole.BUYER_TO_SELLER).rating(4)
                .isHidden(false).createdAt(NOW.minus(Duration.ofDays(8)))
                .build();
        when(reviewRepository.findById(71L)).thenReturn(Optional.of(expired));
        assertThatThrownBy(() -> reviewService.updateReview(buyer, 71L, new UpdateReviewRequest(5, "Late")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.REVIEW_EDIT_WINDOW_EXPIRED);

        // Hidden review rejected
        Review hidden = Review.builder()
                .id(72L).orderId(5L).reviewerId(10L).revieweeId(20L)
                .reviewRole(ReviewRole.BUYER_TO_SELLER).rating(1)
                .isHidden(true).createdAt(NOW.minus(Duration.ofHours(1)))
                .build();
        when(reviewRepository.findById(72L)).thenReturn(Optional.of(hidden));
        assertThatThrownBy(() -> reviewService.updateReview(buyer, 72L, new UpdateReviewRequest(5, "Fix")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.REVIEW_HIDDEN_NOT_EDITABLE);
    }

    @Test
    @DisplayName("getOrderReviews: trả canReview đúng với trạng thái đơn và đánh giá hiện có")
    void getOrderReviews_ComputesCanReview() {
        Order completed = Order.builder()
                .id(6L).buyerId(10L).sellerId(20L).status(OrderStatus.COMPLETED).build();
        when(orderRepository.findById(6L)).thenReturn(Optional.of(completed));
        when(reviewRepository.findByOrderIdOrderByCreatedAtAsc(6L)).thenReturn(List.of());

        OrderReviewsResponse emptyRes = reviewService.getOrderReviews(buyer, 6L);
        assertThat(emptyRes.canReview()).isTrue();
        assertThat(emptyRes.myReview()).isNull();

        Review buyerRev = Review.builder()
                .id(80L).orderId(6L).reviewerId(10L).revieweeId(20L)
                .reviewRole(ReviewRole.BUYER_TO_SELLER).rating(5).build();
        when(reviewRepository.findByOrderIdOrderByCreatedAtAsc(6L)).thenReturn(List.of(buyerRev));
        when(userRepository.findAllById(any())).thenReturn(List.of(User.builder().id(10L).fullName("Buyer").build()));

        OrderReviewsResponse afterRes = reviewService.getOrderReviews(buyer, 6L);
        assertThat(afterRes.canReview()).isFalse();
        assertThat(afterRes.myReview()).isNotNull();
    }
}
