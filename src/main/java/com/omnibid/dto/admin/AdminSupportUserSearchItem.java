package com.omnibid.dto.admin;

import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;

import java.time.Instant;

public record AdminSupportUserSearchItem(
        Long userId,
        String fullName,
        String avatarUrl,
        String email,
        UserRole role,
        UserStatus status,
        Long conversationId,
        long unreadCount,
        Instant lastMessageAt
) {}
