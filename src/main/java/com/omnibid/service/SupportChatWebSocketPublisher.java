package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.dto.websocket.SupportChatEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class SupportChatWebSocketPublisher {

    public static final String ADMIN_SUPPORT_INBOX_TOPIC = "/topic/admin/support-inbox";

    private final SimpMessagingTemplate messagingTemplate;
    private final AfterCommitExecutor afterCommitExecutor;

    public void publish(SupportChatEvent event) {
        if (event == null || event.userId() == null) {
            return;
        }
        String userTopic = "/topic/support/users/" + event.userId();
        afterCommitExecutor.runAfterCommit(() -> {
            sendSafely(userTopic, event);
            sendSafely(ADMIN_SUPPORT_INBOX_TOPIC, event);
        });
    }

    private void sendSafely(String destination, SupportChatEvent event) {
        try {
            log.debug("Broadcasting support chat event {} to {}", event.type(), destination);
            messagingTemplate.convertAndSend(destination, event);
        } catch (Exception ex) {
            log.warn("Failed to broadcast support chat event {} to {}: {}",
                    event.type(), destination, ex.getMessage());
        }
    }
}
