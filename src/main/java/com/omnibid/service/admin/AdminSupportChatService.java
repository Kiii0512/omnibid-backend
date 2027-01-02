package com.omnibid.service.admin;

import com.omnibid.dto.admin.AdminSupportConversationsResponse;
import com.omnibid.dto.admin.AdminSupportUserSearchItem;
import com.omnibid.dto.chat.MarkSupportChatReadResponse;
import com.omnibid.dto.chat.SendSupportChatMessageRequest;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.security.CurrentUser;

import java.util.List;

public interface AdminSupportChatService {

    AdminSupportConversationsResponse getConversations(CurrentUser admin, String filter, String keyword, Integer size);

    List<AdminSupportUserSearchItem> searchUsers(CurrentUser admin, String keyword, Integer size);

    SupportChatThreadResponse getUserThread(CurrentUser admin, Long userId, Long beforeId, Integer size);

    SupportChatMessageResponse sendMessageToUser(CurrentUser admin, Long userId, SendSupportChatMessageRequest request);

    MarkSupportChatReadResponse markUserMessagesRead(CurrentUser admin, Long userId);
}
