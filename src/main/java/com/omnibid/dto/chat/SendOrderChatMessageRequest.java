package com.omnibid.dto.chat;

import jakarta.validation.constraints.NotBlank;

public record SendOrderChatMessageRequest(
        @NotBlank(message = "Nội dung tin nhắn không được để trống")
        String content
) {}
