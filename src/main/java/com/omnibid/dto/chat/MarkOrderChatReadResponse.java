package com.omnibid.dto.chat;

import java.time.Instant;

public record MarkOrderChatReadResponse(
        int updatedCount,
        Instant readAt
) {}
