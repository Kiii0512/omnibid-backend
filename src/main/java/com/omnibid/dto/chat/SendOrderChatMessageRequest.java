package com.omnibid.dto.chat;

import java.util.List;

public record SendOrderChatMessageRequest(
        String content,
        List<Long> attachmentIds
) {
    public SendOrderChatMessageRequest(String content) {
        this(content, null);
    }
}
