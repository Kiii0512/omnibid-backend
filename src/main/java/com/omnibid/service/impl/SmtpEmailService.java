package com.omnibid.service.impl;

import com.omnibid.config.AppProperties;
import com.omnibid.enums.AuthActionTokenType;
import com.omnibid.service.EmailService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.mail.mode", havingValue = "smtp")
public class SmtpEmailService implements EmailService {

    private final JavaMailSender mailSender;
    private final AppProperties appProperties;

    @Override
    public void sendOtpEmail(String toEmail, String recipientName, AuthActionTokenType tokenType, String code, long ttlMinutes) {
        OtpEmailTemplate.RenderedEmail rendered = OtpEmailTemplate.render(recipientName, tokenType, code, ttlMinutes);
        sendHtmlEmail(toEmail, rendered.subject(), rendered.plainText(), rendered.html(), tokenType + " OTP");
    }

    @Override
    public boolean sendWinnerPaymentEmail(WinnerPaymentEmailPayload payload) {
        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderWinnerPayment(payload);
        return sendHtmlEmail(payload.toEmail(), rendered.subject(), rendered.plainText(), rendered.html(),
                "WINNER_PAYMENT order#" + payload.orderId());
    }

    @Override
    public boolean sendAccountWarningEmail(AccountModerationEmailPayload payload) {
        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderAccountWarning(payload);
        return sendHtmlEmail(payload.toEmail(), rendered.subject(), rendered.plainText(), rendered.html(),
                "ACCOUNT_WARNING " + payload.warningCount() + "/" + payload.maxWarningsBeforeBan());
    }

    @Override
    public boolean sendAccountBannedEmail(AccountModerationEmailPayload payload) {
        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderAccountBanned(payload);
        return sendHtmlEmail(payload.toEmail(), rendered.subject(), rendered.plainText(), rendered.html(),
                "ACCOUNT_BANNED");
    }

    @Override
    public boolean sendLeaderEndingSoonEmail(LeaderEndingSoonEmailPayload payload) {
        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderLeaderEndingSoon(payload);
        return sendHtmlEmail(payload.toEmail(), rendered.subject(), rendered.plainText(), rendered.html(),
                "LEADER_ENDING_SOON auction#" + payload.auctionId());
    }

    @Override
    public boolean sendWatchlistOpeningSoonEmail(WatchlistOpeningSoonEmailPayload payload) {
        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderWatchlistOpeningSoon(payload);
        return sendHtmlEmail(payload.toEmail(), rendered.subject(), rendered.plainText(), rendered.html(),
                "WATCHLIST_OPENING_SOON auction#" + payload.auctionId());
    }

    @Override
    public boolean sendNewReviewEmail(NewReviewEmailPayload payload) {
        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderNewReview(payload);
        return sendHtmlEmail(payload.toEmail(), rendered.subject(), rendered.plainText(), rendered.html(),
                "NEW_REVIEW order#" + payload.orderId());
    }

    @Override
    public boolean sendSavedSearchMatchEmail(SavedSearchMatchEmailPayload payload) {
        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderSavedSearchMatch(payload);
        return sendHtmlEmail(payload.toEmail(), rendered.subject(), rendered.plainText(), rendered.html(),
                "SAVED_SEARCH_MATCH auction#" + payload.auctionId());
    }

    private boolean sendHtmlEmail(String toEmail, String subject, String plainText, String html, String logLabel) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(appProperties.getMail().getFrom());
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(plainText, html);
            mailSender.send(message);
            log.info("Sent {} email via SMTP to {}", logLabel, toEmail);
            return true;
        } catch (MessagingException | MailException ex) {
            log.error("Failed to send {} email via SMTP to {}: {}", logLabel, toEmail, ex.getMessage());
            return false;
        }
    }
}
