package com.omnibid.dto.admin;

import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;

import java.time.Instant;

public record AdminUserResponse(
        Long id,
        String fullName,
        String email,
        UserRole role,
        UserStatus status,
        String avatarUrl,
        String phoneNumber,
        Instant createdAt,
        int warningCount,
        int maxWarningsBeforeBan,
        Instant bannedAt,
        String banReason
) {
    public AdminUserResponse(
            Long id,
            String fullName,
            String email,
            UserRole role,
            UserStatus status,
            String avatarUrl,
            String phoneNumber,
            Instant createdAt
    ) {
        this(id, fullName, email, role, status, avatarUrl, phoneNumber, createdAt, 0, 3, null, null);
    }
}
