package com.omnibid.service;

import com.omnibid.enums.AuthActionTokenType;

import java.math.BigDecimal;
import java.time.Instant;

public interface EmailService {

    record WinnerPaymentEmailPayload(
            String toEmail,
            String recipientName,
            String productTitle,
            BigDecimal finalPrice,
            Long orderId,
            Instant paymentDeadline,
            String paymentUrl,
            int maxWarningsBeforeBan
    ) {}

    record AccountModerationEmailPayload(
            String toEmail,
            String recipientName,
            int warningCount,
            int maxWarningsBeforeBan,
            String reasonDetail,
            String banReason
    ) {}

    record LeaderEndingSoonEmailPayload(
            String toEmail,
            String recipientName,
            Long auctionId,
            String productTitle,
            BigDecimal leadingPrice,
            Instant endTime,
            String remainingLabel,
            String auctionUrl
    ) {}

    void sendOtpEmail(String toEmail, String recipientName, AuthActionTokenType tokenType, String code, long ttlMinutes);

    boolean sendWinnerPaymentEmail(WinnerPaymentEmailPayload payload);

    boolean sendAccountWarningEmail(AccountModerationEmailPayload payload);

    boolean sendAccountBannedEmail(AccountModerationEmailPayload payload);

    boolean sendLeaderEndingSoonEmail(LeaderEndingSoonEmailPayload payload);
}
