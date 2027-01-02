package com.omnibid.dto.chat;

import java.time.Instant;

public record MarkSupportChatReadResponse(
        int updatedCount,
        Instant readAt
) {}
