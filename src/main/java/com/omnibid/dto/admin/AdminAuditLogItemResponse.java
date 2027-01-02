package com.omnibid.dto.admin;

import java.time.Instant;

public record AdminAuditLogItemResponse(
        Long id,
        Long adminId,
        String adminName,
        String adminEmail,
        String action,
        String targetType,
        Long targetId,
        String detail,
        Instant createdAt
) {}
