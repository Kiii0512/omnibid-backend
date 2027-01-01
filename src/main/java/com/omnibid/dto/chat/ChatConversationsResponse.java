package com.omnibid.dto.chat;

import java.util.List;

public record ChatConversationsResponse(
        long totalUnreadMessages,
        long totalUnreadConversations,
        List<ChatConversationItemResponse> conversations
) {}
