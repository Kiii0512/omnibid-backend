package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.MarkOrderChatReadResponse;
import com.omnibid.dto.chat.OrderChatMessageResponse;
import com.omnibid.dto.chat.OrderChatResponse;
import com.omnibid.dto.chat.SendOrderChatMessageRequest;
import com.omnibid.dto.websocket.OrderChatEvent;
import com.omnibid.entity.Order;
import com.omnibid.entity.OrderChatMessage;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderChatEventType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.OrderChatMessageRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.OrderAccessPolicy;
import com.omnibid.service.impl.OrderChatServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderChatServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-05T10:00:00Z");

    @Mock private OrderRepository orderRepository;
    @Mock private OrderChatMessageRepository chatMessageRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private NotificationService notificationService;
    @Mock private OrderChatWebSocketPublisher chatWebSocketPublisher;
    @Mock private SimpMessagingTemplate messagingTemplate;

    private OrderChatServiceImpl chatService;
    private CurrentUser buyer;
    private CurrentUser seller;
    private CurrentUser admin;
    private CurrentUser outsider;

    @BeforeEach
    void setUp() {
        chatService = new OrderChatServiceImpl(
                orderRepository,
                chatMessageRepository,
                userRepository,
                notificationRepository,
                new OrderAccessPolicy(),
                notificationService,
                chatWebSocketPublisher,
                new AppProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        buyer = new CurrentUser(10L, false);
        seller = new CurrentUser(20L, false);
        admin = new CurrentUser(99L, true);
        outsider = new CurrentUser(30L, false);
    }

    @Test
    @DisplayName("getMessages: phân trang ngược beforeId, trả thứ tự tăng dần, ADMIN có unreadCount=0, chặn outsider")
    void getMessages_PaginationAndRoles() {
        Order order = Order.builder().id(1L).buyerId(10L).sellerId(20L).status(OrderStatus.PAID).build();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(chatMessageRepository.findBeforeIdByOrderId(eq(1L), eq(15L), any(Pageable.class)))
                .thenReturn(List.of(
                        OrderChatMessage.builder().id(14L).orderId(1L).senderId(20L).content("Tin 2").createdAt(NOW.minusSeconds(10)).build(),
                        OrderChatMessage.builder().id(13L).orderId(1L).senderId(10L).content("Tin 1").createdAt(NOW.minusSeconds(20)).build(),
                        OrderChatMessage.builder().id(12L).orderId(1L).senderId(10L).content("Tin 0").createdAt(NOW.minusSeconds(30)).build()
                ));
        when(chatMessageRepository.countByOrderId(1L)).thenReturn(10L);
        when(chatMessageRepository.countByOrderIdAndSenderIdNotAndReadAtIsNull(1L, 10L)).thenReturn(2L);
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(10L).fullName("Người Mua").email("secret@a.com").build(),
                User.builder().id(20L).fullName("Người Bán").email("secret@b.com").build()
        ));

        OrderChatResponse buyerRes = chatService.getMessages(buyer, 1L, 15L, 2);
        assertThat(buyerRes.isOpen()).isTrue();
        assertThat(buyerRes.closedReason()).isNull();
        assertThat(buyerRes.hasMore()).isTrue();
        assertThat(buyerRes.nextBeforeId()).isEqualTo(13L);
        assertThat(buyerRes.unreadCount()).isEqualTo(2L);
        assertThat(buyerRes.messages()).extracting(OrderChatMessageResponse::id).containsExactly(13L, 14L);
        assertThat(buyerRes.messages().get(0).senderRole()).isEqualTo("BUYER");
        assertThat(buyerRes.messages().get(1).senderRole()).isEqualTo("SELLER");

        OrderChatResponse adminRes = chatService.getMessages(admin, 1L, 15L, 2);
        assertThat(adminRes.unreadCount()).isZero();

        assertThatThrownBy(() -> chatService.getMessages(outsider, 1L, null, 50))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("sendMessage: gửi tin hợp lệ, phát MESSAGE_SENT và chống spam noti ORDER_CHAT_MESSAGE")
    void sendMessage_BroadcastsAndDedupesUnreadNotification() {
        Order order = Order.builder().id(2L).buyerId(10L).sellerId(20L).status(OrderStatus.SHIPPING).build();
        when(orderRepository.findById(2L)).thenReturn(Optional.of(order));
        when(chatMessageRepository.saveAndFlush(any(OrderChatMessage.class))).thenAnswer(inv -> {
            OrderChatMessage m = inv.getArgument(0);
            m.setId(50L);
            m.setCreatedAt(NOW);
            return m;
        });
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(10L).fullName("Người Mua").build(),
                User.builder().id(20L).fullName("Người Bán").build()
        ));
        when(notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                20L, NotificationType.ORDER_CHAT_MESSAGE, "ORDER", 2L
        )).thenReturn(false, true);

        OrderChatMessageResponse first = chatService.sendMessage(buyer, 2L, new SendOrderChatMessageRequest("  Xin chào  "));
        assertThat(first.content()).isEqualTo("Xin chào");
        assertThat(first.senderRole()).isEqualTo("BUYER");
        verify(chatWebSocketPublisher, times(1)).publish(argThat(e -> e.type() == OrderChatEventType.MESSAGE_SENT));
        verify(notificationService, times(1)).notify(
                eq(20L), eq(NotificationType.ORDER_CHAT_MESSAGE), anyString(), anyString(), eq("ORDER"), eq(2L)
        );

        // 2nd message while unread noti exists -> broadcasts WS but does NOT spam another noti
        chatService.sendMessage(buyer, 2L, new SendOrderChatMessageRequest("Nhắn câu thứ 2"));
        verify(chatWebSocketPublisher, times(2)).publish(any());
        verify(notificationService, times(1)).notify(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("sendMessage: chặn ADMIN, outsider, đơn COMPLETED/CANCELLED/EXPIRED và nội dung rỗng/>1000 ký tự")
    void sendMessage_GuardsClosedAdminAndValidation() {
        Order open = Order.builder().id(3L).buyerId(10L).sellerId(20L).status(OrderStatus.PENDING_PAYMENT).build();
        when(orderRepository.findById(3L)).thenReturn(Optional.of(open));

        assertThatThrownBy(() -> chatService.sendMessage(admin, 3L, new SendOrderChatMessageRequest("Hi")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.ORDER_CHAT_ADMIN_READ_ONLY);

        assertThatThrownBy(() -> chatService.sendMessage(outsider, 3L, new SendOrderChatMessageRequest("Hi")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.FORBIDDEN);

        assertThatThrownBy(() -> chatService.sendMessage(buyer, 3L, new SendOrderChatMessageRequest("   ")))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThatThrownBy(() -> chatService.sendMessage(buyer, 3L, new SendOrderChatMessageRequest("A".repeat(1001))))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        for (OrderStatus closedStatus : List.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED, OrderStatus.EXPIRED)) {
            Order closed = Order.builder().id(4L).buyerId(10L).sellerId(20L).status(closedStatus).build();
            when(orderRepository.findById(4L)).thenReturn(Optional.of(closed));
            assertThatThrownBy(() -> chatService.sendMessage(buyer, 4L, new SendOrderChatMessageRequest("Hi")))
                    .isInstanceOf(BusinessException.class)
                    .extracting("code")
                    .isEqualTo(ErrorCode.ORDER_CHAT_CLOSED);
        }
    }

    @Test
    @DisplayName("markAsRead: cập nhật atomic, chỉ phát MESSAGES_READ khi updatedCount > 0 và chặn ADMIN")
    void markAsRead_AtomicAndBroadcastsWhenUpdated() {
        Order order = Order.builder().id(5L).buyerId(10L).sellerId(20L).status(OrderStatus.PAID).build();
        when(orderRepository.findById(5L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> chatService.markAsRead(admin, 5L))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.ORDER_CHAT_ADMIN_READ_ONLY);

        when(chatMessageRepository.markUnreadAsRead(5L, 10L, NOW)).thenReturn(3, 0);

        MarkOrderChatReadResponse first = chatService.markAsRead(buyer, 5L);
        assertThat(first.updatedCount()).isEqualTo(3);
        assertThat(first.readAt()).isEqualTo(NOW);
        verify(chatWebSocketPublisher, times(1)).publish(argThat(e ->
                e.type() == OrderChatEventType.MESSAGES_READ && e.readerId().equals(10L) && e.updatedCount() == 3
        ));

        MarkOrderChatReadResponse second = chatService.markAsRead(buyer, 5L);
        assertThat(second.updatedCount()).isZero();
        verify(chatWebSocketPublisher, times(1)).publish(any());
    }

    @Test
    @DisplayName("OrderChatWebSocketPublisher: phát CHAT_CLOSED đúng topic và nuốt lỗi push an toàn")
    void publisher_EmitsChatClosedAndSwallowsBrokerFailure() {
        OrderChatWebSocketPublisher publisher = new OrderChatWebSocketPublisher(messagingTemplate, new AfterCommitExecutor());
        Order completed = Order.builder().id(88L).status(OrderStatus.COMPLETED).build();

        publisher.publishChatClosed(completed);

        ArgumentCaptor<OrderChatEvent> cap = ArgumentCaptor.forClass(OrderChatEvent.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/orders/88/chat"), cap.capture());
        assertThat(cap.getValue().type()).isEqualTo(OrderChatEventType.CHAT_CLOSED);
        assertThat(cap.getValue().orderStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(cap.getValue().closedReason()).isEqualTo("COMPLETED");

        doThrow(new RuntimeException("broker down")).when(messagingTemplate).convertAndSend(anyString(), any(Object.class));
        assertThatCode(() -> publisher.publishChatClosed(completed)).doesNotThrowAnyException();
    }
}
