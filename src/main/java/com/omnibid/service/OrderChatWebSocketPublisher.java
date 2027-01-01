package com.omnibid.service;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.dto.websocket.OrderChatEvent;
import com.omnibid.entity.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderChatWebSocketPublisher {

    private final SimpMessagingTemplate messagingTemplate;
    private final AfterCommitExecutor afterCommitExecutor;

    public void publish(OrderChatEvent event) {
        if (event == null || event.orderId() == null) {
            return;
        }
        String destination = "/topic/orders/" + event.orderId() + "/chat";
        afterCommitExecutor.runAfterCommit(() -> {
            try {
                log.debug("Broadcasting order chat event {} to {}", event.type(), destination);
                messagingTemplate.convertAndSend(destination, event);
            } catch (Exception ex) {
                log.warn("Failed to broadcast order chat event {} to {}: {}",
                        event.type(), destination, ex.getMessage());
            }
        });
    }

    public void publishChatClosed(Order order) {
        if (order == null || order.getId() == null) {
            return;
        }
        String reason = OrderChatPolicy.closedReason(order.getStatus());
        if (reason == null) {
            return;
        }
        publish(OrderChatEvent.chatClosed(order.getId(), order.getStatus(), reason));
    }
}
