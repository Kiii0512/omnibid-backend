package com.omnibid.service.impl;

import com.omnibid.dto.notification.NotificationResponse;
import com.omnibid.entity.Notification;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.UserRole;
import com.omnibid.event.NotificationRequested;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationPersistenceService {

    public record PersistedNotification(String recipientUsername, NotificationResponse response) {}

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PersistedNotification persistIfEligible(NotificationRequested event) {
        User recipient = userRepository.findById(event.userId()).orElse(null);
        if (recipient == null) {
            log.warn("Bỏ qua thông báo vì không tìm thấy người nhận userId={}", event.userId());
            return null;
        }
        if (recipient.getRole() == UserRole.ADMIN && event.type() != NotificationType.SUPPORT_CHAT_MESSAGE) {
            log.debug("Bỏ qua thông báo cho tài khoản ADMIN userId={} type={}", event.userId(), event.type());
            return null;
        }

        Notification notification = Notification.builder()
                .userId(event.userId())
                .type(event.type())
                .title(event.title())
                .content(event.content())
                .refType(event.refType())
                .refId(event.refId())
                .isRead(false)
                .build();

        Notification saved = notificationRepository.save(notification);
        log.info("Saved notification id={} type={} for user={}", saved.getId(), event.type(), event.userId());
        return new PersistedNotification(recipient.getEmail(), NotificationResponse.from(saved));
    }
}
