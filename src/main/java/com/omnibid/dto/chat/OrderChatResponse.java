package com.omnibid.dto.chat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.enums.OrderStatus;

import java.util.List;

public record OrderChatResponse(
        Long orderId,
        OrderStatus orderStatus,
        @JsonProperty("isOpen")
        boolean isOpen,
        String closedReason,
        long totalCount,
        long unreadCount,
        boolean hasMore,
        Long nextBeforeId,
        Long buyerId,
        String buyerName,
        String buyerAvatarUrl,
        Long sellerId,
        String sellerName,
        String sellerAvatarUrl,
        List<OrderChatMessageResponse> messages
) {}
