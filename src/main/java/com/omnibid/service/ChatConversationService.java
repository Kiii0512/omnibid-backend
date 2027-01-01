package com.omnibid.service;

import com.omnibid.dto.chat.ChatConversationsResponse;

public interface ChatConversationService {

    ChatConversationsResponse getMyConversations(Long userId, String filter, Integer size);
}
