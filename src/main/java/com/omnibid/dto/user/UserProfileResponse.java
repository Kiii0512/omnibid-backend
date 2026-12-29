package com.omnibid.dto.user;

import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;

import java.time.Instant;

public record UserProfileResponse(
        Long id,
        String fullName,
        String email,
        String phoneNumber,
        String avatarUrl,
        String address,
        UserRole role,
        UserStatus status,
        Instant createdAt,
        boolean emailVerified,
        boolean hasPassword,
        int warningCount,
        int maxWarningsBeforeBan,
        Instant bannedAt,
        String banReason
) {
    public UserProfileResponse(
            Long id,
            String fullName,
            String email,
            String phoneNumber,
            String avatarUrl,
            String address,
            UserRole role,
            UserStatus status,
            Instant createdAt,
            boolean emailVerified,
            boolean hasPassword
    ) {
        this(id, fullName, email, phoneNumber, avatarUrl, address, role, status, createdAt, emailVerified, hasPassword,
                0, 3, null, null);
    }
}

