package com.omnibid.dto.admin;

import com.omnibid.enums.SupportChatSenderRole;
import com.omnibid.enums.UserStatus;

import java.time.Instant;
import java.util.List;

public record AdminSupportConversationsResponse(
        long totalUnreadMessages,
        long totalUnreadConversations,
        List<AdminSupportConversationItem> conversations
) {
    public record AdminSupportConversationItem(
            Long conversationId,
            Long userId,
            String userName,
            String userAvatarUrl,
            String userEmail,
            UserStatus userStatus,
            Long lastMessageId,
            String lastMessageContent,
            SupportChatSenderRole lastMessageSenderRole,
            Instant lastMessageAt,
            long unreadCount,
            Instant createdAt
    ) {}
}
