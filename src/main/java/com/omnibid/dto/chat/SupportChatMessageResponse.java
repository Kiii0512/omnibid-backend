package com.omnibid.dto.chat;

import com.omnibid.enums.SupportChatSenderRole;

import java.time.Instant;
import java.util.List;

public record SupportChatMessageResponse(
        Long id,
        Long conversationId,
        Long senderId,
        String senderName,
        String senderAvatarUrl,
        SupportChatSenderRole senderRole,
        String content,
        List<ChatAttachmentResponse> attachments,
        Instant createdAt,
        Instant readAt
) {}
