package com.omnibid.dto.chat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.omnibid.enums.OrderStatus;

import java.time.Instant;

public record ChatConversationItemResponse(
        Long orderId,
        OrderStatus orderStatus,
        @JsonProperty("isOpen")
        boolean isOpen,
        String closedReason,
        String productTitle,
        String productThumbnailUrl,
        Long counterpartyId,
        String counterpartyName,
        String counterpartyAvatarUrl,
        String counterpartyRole,
        Long lastMessageId,
        String lastMessageContent,
        Long lastMessageSenderId,
        Instant lastMessageAt,
        long unreadCount,
        Instant orderCreatedAt
) {}
