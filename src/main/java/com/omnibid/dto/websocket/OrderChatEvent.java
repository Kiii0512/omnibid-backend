package com.omnibid.dto.websocket;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.omnibid.dto.chat.OrderChatMessageResponse;
import com.omnibid.enums.OrderChatEventType;
import com.omnibid.enums.OrderStatus;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderChatEvent(
        OrderChatEventType type,
        Long orderId,
        OrderStatus orderStatus,
        String closedReason,
        OrderChatMessageResponse message,
        Long readerId,
        Instant readAt,
        Integer updatedCount
) {
    public static OrderChatEvent messageSent(Long orderId, OrderStatus orderStatus, OrderChatMessageResponse message) {
        return new OrderChatEvent(OrderChatEventType.MESSAGE_SENT, orderId, orderStatus, null, message, null, null, null);
    }

    public static OrderChatEvent messagesRead(
            Long orderId,
            OrderStatus orderStatus,
            Long readerId,
            Instant readAt,
            int updatedCount
    ) {
        return new OrderChatEvent(
                OrderChatEventType.MESSAGES_READ, orderId, orderStatus, null, null, readerId, readAt, updatedCount
        );
    }

    public static OrderChatEvent chatClosed(Long orderId, OrderStatus orderStatus, String closedReason) {
        return new OrderChatEvent(
                OrderChatEventType.CHAT_CLOSED, orderId, orderStatus, closedReason, null, null, null, null
        );
    }
}
