package com.omnibid.service;

import com.omnibid.dto.chat.MarkOrderChatReadResponse;
import com.omnibid.dto.chat.OrderChatMessageResponse;
import com.omnibid.dto.chat.OrderChatResponse;
import com.omnibid.dto.chat.SendOrderChatMessageRequest;
import com.omnibid.security.CurrentUser;

public interface OrderChatService {

    OrderChatResponse getMessages(CurrentUser currentUser, Long orderId, Long beforeId, Integer size);

    OrderChatMessageResponse sendMessage(CurrentUser currentUser, Long orderId, SendOrderChatMessageRequest request);

    MarkOrderChatReadResponse markAsRead(CurrentUser currentUser, Long orderId);
}
