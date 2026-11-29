package com.omnibid.service.impl;

import com.omnibid.dto.notification.NotificationResponse;
import com.omnibid.service.NotificationRealtimePublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationRealtimePublisherImpl implements NotificationRealtimePublisher {

    public static final String USER_NOTIFICATIONS_DESTINATION = "/queue/notifications";

    private final SimpMessagingTemplate messagingTemplate;

    @Override
    public void publishToUser(String username, NotificationResponse notification) {
        if (!StringUtils.hasText(username) || notification == null) {
            return;
        }
        try {
            messagingTemplate.convertAndSendToUser(
                    username,
                    USER_NOTIFICATIONS_DESTINATION,
                    notification
            );
            log.debug("Pushed realtime notification id={} type={} to user={}",
                    notification.getId(), notification.getType(), username);
        } catch (Exception ex) {
            log.warn("Failed to push realtime notification id={} to user={}: {}",
                    notification.getId(), username, ex.getMessage());
        }
    }
}
