package com.omnibid.dto.chat;

import com.omnibid.enums.UserStatus;

import java.util.List;

public record SupportChatThreadResponse(
        Long userId,
        String userName,
        String userAvatarUrl,
        UserStatus userStatus,
        Long conversationId,
        long totalCount,
        long unreadCount,
        boolean hasMore,
        Long nextBeforeId,
        List<SupportChatMessageResponse> messages
) {}
