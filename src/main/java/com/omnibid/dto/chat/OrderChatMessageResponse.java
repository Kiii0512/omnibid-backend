package com.omnibid.dto.chat;

import java.time.Instant;

public record OrderChatMessageResponse(
        Long id,
        Long orderId,
        Long senderId,
        String senderName,
        String senderRole,
        String content,
        Instant createdAt,
        Instant readAt
) {}
