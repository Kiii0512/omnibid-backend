package com.omnibid.service;

import com.omnibid.dto.chat.MarkSupportChatReadResponse;
import com.omnibid.dto.chat.SendSupportChatMessageRequest;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.security.CurrentUser;

public interface SupportChatService {

    SupportChatThreadResponse getMyThread(CurrentUser currentUser, Long beforeId, Integer size);

    SupportChatMessageResponse sendMyMessage(CurrentUser currentUser, SendSupportChatMessageRequest request);

    MarkSupportChatReadResponse markMyRead(CurrentUser currentUser);
}
