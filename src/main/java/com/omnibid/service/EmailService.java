package com.omnibid.service;

import com.omnibid.enums.AuthActionTokenType;

public interface EmailService {

    void sendOtpEmail(String toEmail, String recipientName, AuthActionTokenType tokenType, String code, long ttlMinutes);
}
