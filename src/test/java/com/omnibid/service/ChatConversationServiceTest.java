package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.ChatConversationItemResponse;
import com.omnibid.dto.chat.ChatConversationsResponse;
import com.omnibid.entity.Order;
import com.omnibid.entity.OrderChatMessage;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.OrderStatus;
import com.omnibid.repository.OrderChatMessageRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.service.impl.ChatConversationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatConversationServiceTest {

    private static final Instant T0 = Instant.parse("2026-07-06T08:00:00Z");

    @Mock private OrderRepository orderRepository;
    @Mock private OrderChatMessageRepository chatMessageRepository;
    @Mock private ProductRepository productRepository;
    @Mock private ProductImageRepository productImageRepository;
    @Mock private UserRepository userRepository;

    private ChatConversationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ChatConversationServiceImpl(
                orderRepository,
                chatMessageRepository,
                productRepository,
                productImageRepository,
                userRepository,
                new AppProperties()
        );
    }

    @Test
    @DisplayName("Hiển thị đơn mở 0 tin, ẩn đơn đóng 0 tin, giữ đơn đóng >=1 tin, sắp xếp theo hoạt động gần nhất và không lộ đơn người khác")
    void visibilitySortingAndOwnershipGuard() {
        Long callerId = 10L;

        // Open order with 0 messages (newest orderCreatedAt = T0 + 300s) -> VISIBLE
        Order openNoMsg = Order.builder()
                .id(1L).productId(101L).buyerId(10L).sellerId(20L)
                .status(OrderStatus.PENDING_PAYMENT).createdAt(T0.plusSeconds(300)).build();

        // Closed order with 0 messages -> HIDDEN
        Order closedNoMsg = Order.builder()
                .id(2L).productId(102L).buyerId(10L).sellerId(21L)
                .status(OrderStatus.COMPLETED).createdAt(T0.plusSeconds(100)).build();

        // Closed order with >= 1 message (lastMessageAt = T0 + 600s -> newest activity!) -> VISIBLE
        Order closedWithMsg = Order.builder()
                .id(3L).productId(103L).buyerId(22L).sellerId(10L)
                .status(OrderStatus.COMPLETED).createdAt(T0.plusSeconds(50)).build();

        // Someone else's order (defense-in-depth check, e.g. admin not a party) -> EXCLUDED
        Order someoneElse = Order.builder()
                .id(4L).productId(104L).buyerId(90L).sellerId(91L)
                .status(OrderStatus.PAID).createdAt(T0.plusSeconds(900)).build();

        when(orderRepository.findChatEligibleOrdersByUserId(eq(callerId), any()))
                .thenReturn(List.of(openNoMsg, closedNoMsg, closedWithMsg, someoneElse));
        when(chatMessageRepository.findLatestMessageIdsByOrderIds(any()))
                .thenReturn(List.<Object[]>of(new Object[]{3L, 300L}));
        when(chatMessageRepository.findAllById(any()))
                .thenReturn(List.of(OrderChatMessage.builder()
                        .id(300L).orderId(3L).senderId(22L).content("Cảm ơn shop!")
                        .createdAt(T0.plusSeconds(600)).build()));
        when(chatMessageRepository.countUnreadByOrderIds(any(), eq(callerId)))
                .thenReturn(List.<Object[]>of(new Object[]{3L, 2L}));

        when(productRepository.findAllById(any())).thenReturn(List.of(
                Product.builder().id(101L).title("Đồng hồ không ảnh").build(),
                Product.builder().id(103L).title("Máy ảnh cổ").build()
        ));
        // Only product 103 has an image; product 101 has none -> thumbnail must be null safely
        when(productImageRepository.findByProductIdInOrderByIdAsc(any())).thenReturn(List.of(
                ProductImage.builder().id(1L).productId(103L).imageUrl("https://cdn/103.jpg").isPrimary(true).build()
        ));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(20L).fullName("Người Bán A").email("secret@a.com").build(),
                User.builder().id(22L).fullName("Người Mua B").email("secret@b.com").build()
        ));

        ChatConversationsResponse res = service.getMyConversations(callerId, "all", 30);

        assertThat(res.totalUnreadMessages()).isEqualTo(2L);
        assertThat(res.totalUnreadConversations()).isEqualTo(1L);
        assertThat(res.conversations()).extracting(ChatConversationItemResponse::orderId).containsExactly(3L, 1L);

        ChatConversationItemResponse first = res.conversations().get(0);
        assertThat(first.isOpen()).isFalse();
        assertThat(first.closedReason()).isEqualTo("COMPLETED");
        assertThat(first.counterpartyId()).isEqualTo(22L);
        assertThat(first.counterpartyRole()).isEqualTo("BUYER");
        assertThat(first.productThumbnailUrl()).isEqualTo("https://cdn/103.jpg");
        assertThat(first.unreadCount()).isEqualTo(2L);

        ChatConversationItemResponse second = res.conversations().get(1);
        assertThat(second.isOpen()).isTrue();
        assertThat(second.closedReason()).isNull();
        assertThat(second.counterpartyRole()).isEqualTo("SELLER");
        assertThat(second.productThumbnailUrl()).isNull();
        assertThat(second.lastMessageId()).isNull();
    }

    @Test
    @DisplayName("filter=open và filter=unread lọc danh sách đúng nhưng giữ tổng badge toàn cục chính xác")
    void filtersPreserveGlobalUnreadTotalsAndRejectInvalidFilter() {
        Long callerId = 10L;
        Order openRead = Order.builder()
                .id(11L).productId(201L).buyerId(10L).sellerId(30L)
                .status(OrderStatus.PAID).createdAt(T0.plusSeconds(100)).build();
        Order closedUnread = Order.builder()
                .id(12L).productId(202L).buyerId(10L).sellerId(31L)
                .status(OrderStatus.EXPIRED).createdAt(T0.plusSeconds(50)).build();

        when(orderRepository.findChatEligibleOrdersByUserId(eq(callerId), any()))
                .thenReturn(List.of(openRead, closedUnread));
        when(chatMessageRepository.findLatestMessageIdsByOrderIds(any()))
                .thenReturn(List.<Object[]>of(new Object[]{12L, 500L}));
        when(chatMessageRepository.findAllById(any()))
                .thenReturn(List.of(OrderChatMessage.builder()
                        .id(500L).orderId(12L).senderId(31L).content("Tin chưa đọc")
                        .createdAt(T0.plusSeconds(200)).build()));
        when(chatMessageRepository.countUnreadByOrderIds(any(), eq(callerId)))
                .thenReturn(List.<Object[]>of(new Object[]{12L, 4L}));
        when(productRepository.findAllById(any())).thenReturn(List.of(
                Product.builder().id(201L).title("SP mở").build(),
                Product.builder().id(202L).title("SP hết hạn").build()
        ));
        when(productImageRepository.findByProductIdInOrderByIdAsc(any())).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(30L).fullName("Shop 1").build(),
                User.builder().id(31L).fullName("Shop 2").build()
        ));

        ChatConversationsResponse openOnly = service.getMyConversations(callerId, "open", 30);
        assertThat(openOnly.totalUnreadMessages()).isEqualTo(4L);
        assertThat(openOnly.totalUnreadConversations()).isEqualTo(1L);
        assertThat(openOnly.conversations()).extracting(ChatConversationItemResponse::orderId).containsExactly(11L);

        ChatConversationsResponse unreadOnly = service.getMyConversations(callerId, "unread", 30);
        assertThat(unreadOnly.totalUnreadMessages()).isEqualTo(4L);
        assertThat(unreadOnly.totalUnreadConversations()).isEqualTo(1L);
        assertThat(unreadOnly.conversations()).extracting(ChatConversationItemResponse::orderId).containsExactly(12L);

        assertThatThrownBy(() -> service.getMyConversations(callerId, "invalid", 30))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
