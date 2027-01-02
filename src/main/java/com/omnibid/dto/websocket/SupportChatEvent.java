package com.omnibid.dto.websocket;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.enums.SupportChatEventType;
import com.omnibid.enums.SupportChatSenderRole;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SupportChatEvent(
        SupportChatEventType type,
        Long userId,
        Long conversationId,
        SupportChatMessageResponse message,
        SupportChatSenderRole readerRole,
        Long readerId,
        Instant readAt,
        Integer updatedCount
) {
    public static SupportChatEvent messageSent(
            Long userId,
            Long conversationId,
            SupportChatMessageResponse message
    ) {
        return new SupportChatEvent(
                SupportChatEventType.MESSAGE_SENT, userId, conversationId, message, null, null, null, null
        );
    }

    public static SupportChatEvent messagesRead(
            Long userId,
            Long conversationId,
            SupportChatSenderRole readerRole,
            Long readerId,
            Instant readAt,
            int updatedCount
    ) {
        return new SupportChatEvent(
                SupportChatEventType.MESSAGES_READ, userId, conversationId, null, readerRole, readerId, readAt, updatedCount
        );
    }
}
