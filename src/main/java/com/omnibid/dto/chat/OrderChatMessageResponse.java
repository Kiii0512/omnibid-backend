package com.omnibid.dto.chat;

import java.time.Instant;
import java.util.List;

public record OrderChatMessageResponse(
        Long id,
        Long orderId,
        Long senderId,
        String senderName,
        String senderAvatarUrl,
        String senderRole,
        String content,
        List<ChatAttachmentResponse> attachments,
        Instant createdAt,
        Instant readAt
) {}
