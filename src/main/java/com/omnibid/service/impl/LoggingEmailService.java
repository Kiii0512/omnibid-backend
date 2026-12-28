package com.omnibid.service.impl;

import com.omnibid.enums.AuthActionTokenType;
import com.omnibid.service.EmailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@ConditionalOnProperty(name = "app.mail.mode", havingValue = "log", matchIfMissing = true)
public class LoggingEmailService implements EmailService {

    @Override
    public void sendOtpEmail(String toEmail, String recipientName, AuthActionTokenType tokenType, String code, long ttlMinutes) {
        log.info("[MAIL-LOG] to={} type={} otp={} ttlMinutes={}", toEmail, tokenType, code, ttlMinutes);
    }
}
