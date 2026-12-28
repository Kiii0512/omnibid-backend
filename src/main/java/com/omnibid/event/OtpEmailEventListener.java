package com.omnibid.event;

import com.omnibid.service.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class OtpEmailEventListener {

    private final EmailService emailService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleOtpEmailEvent(OtpEmailEvent event) {
        try {
            emailService.sendOtpEmail(
                    event.toEmail(),
                    event.recipientName(),
                    event.tokenType(),
                    event.code(),
                    event.ttlMinutes()
            );
        } catch (RuntimeException ex) {
            log.error("Failed to dispatch {} OTP email to {} after commit: {}",
                    event.tokenType(), event.toEmail(), ex.getMessage());
        }
    }
}
