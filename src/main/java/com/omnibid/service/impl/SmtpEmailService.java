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

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(appProperties.getMail().getFrom());
            helper.setTo(toEmail);
            helper.setSubject(rendered.subject());
            helper.setText(rendered.plainText(), rendered.html());
            mailSender.send(message);
            log.info("Sent {} OTP email via SMTP to {}", tokenType, toEmail);
        } catch (MessagingException | MailException ex) {
            log.error("Failed to send {} OTP email via SMTP to {}: {}", tokenType, toEmail, ex.getMessage());
        }
    }
}
