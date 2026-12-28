package com.omnibid.event;

import com.omnibid.enums.AuthActionTokenType;

public record OtpEmailEvent(
        String toEmail,
        String recipientName,
        AuthActionTokenType tokenType,
        String code,
        long ttlMinutes
) {}
