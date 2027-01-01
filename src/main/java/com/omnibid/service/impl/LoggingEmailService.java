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

    @Override
    public boolean sendWinnerPaymentEmail(WinnerPaymentEmailPayload payload) {
        log.info("[MAIL-LOG] to={} type=WINNER_PAYMENT orderId={} price={} deadline={} url={}",
                payload.toEmail(), payload.orderId(), payload.finalPrice(), payload.paymentDeadline(), payload.paymentUrl());
        return true;
    }

    @Override
    public boolean sendAccountWarningEmail(AccountModerationEmailPayload payload) {
        log.info("[MAIL-LOG] to={} type=ACCOUNT_WARNING count={}/{} reason={}",
                payload.toEmail(), payload.warningCount(), payload.maxWarningsBeforeBan(), payload.reasonDetail());
        return true;
    }

    @Override
    public boolean sendAccountBannedEmail(AccountModerationEmailPayload payload) {
        log.info("[MAIL-LOG] to={} type=ACCOUNT_BANNED reason={}",
                payload.toEmail(), payload.banReason());
        return true;
    }

    @Override
    public boolean sendLeaderEndingSoonEmail(LeaderEndingSoonEmailPayload payload) {
        log.info("[MAIL-LOG] to={} type=LEADER_ENDING_SOON auctionId={} price={} remaining={} endTime={} url={}",
                payload.toEmail(), payload.auctionId(), payload.leadingPrice(),
                payload.remainingLabel(), payload.endTime(), payload.auctionUrl());
        return true;
    }

    @Override
    public boolean sendWatchlistOpeningSoonEmail(WatchlistOpeningSoonEmailPayload payload) {
        log.info("[MAIL-LOG] to={} type=WATCHLIST_OPENING_SOON auctionId={} startPrice={} startTime={} url={}",
                payload.toEmail(), payload.auctionId(), payload.startPrice(),
                payload.startTime(), payload.auctionUrl());
        return true;
    }

    @Override
    public boolean sendNewReviewEmail(NewReviewEmailPayload payload) {
        log.info("[MAIL-LOG] to={} type=NEW_REVIEW orderId={} rating={} reviewer={} url={}",
                payload.toEmail(), payload.orderId(), payload.rating(),
                payload.reviewerName(), payload.orderUrl());
        return true;
    }

    @Override
    public boolean sendSavedSearchMatchEmail(SavedSearchMatchEmailPayload payload) {
        log.info("[MAIL-LOG] to={} type=SAVED_SEARCH_MATCH label={} auctionId={} price={} url={}",
                payload.toEmail(), payload.searchLabel(), payload.auctionId(),
                payload.currentPrice(), payload.auctionUrl());
        return true;
    }
}
