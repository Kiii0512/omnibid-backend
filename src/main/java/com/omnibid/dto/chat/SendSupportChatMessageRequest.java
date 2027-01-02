package com.omnibid.dto.chat;

import java.util.List;

public record SendSupportChatMessageRequest(
        String content,
        List<Long> attachmentIds
) {
    public SendSupportChatMessageRequest(String content) {
        this(content, null);
    }
}
