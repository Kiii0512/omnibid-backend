package com.omnibid.security;

import com.omnibid.entity.Order;
import com.omnibid.entity.User;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class OrderChatSubscriptionAuthorizer {

    private static final String ORDER_TOPIC_ROOT = "/topic/orders";
    private static final String ORDER_TOPIC_PREFIX = "/topic/orders/";
    private static final Pattern ORDER_CHAT_TOPIC_PATTERN = Pattern.compile("^/topic/orders/(\\d+)/chat$");

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final OrderAccessPolicy orderAccessPolicy;

    public boolean isOrderDestination(String destination) {
        if (destination == null) {
            return false;
        }
        return ORDER_TOPIC_ROOT.equals(destination) || destination.startsWith(ORDER_TOPIC_PREFIX);
    }

    public void authorizeSend(Message<?> message, StompHeaderAccessor accessor) {
        String destination = accessor != null ? accessor.getDestination() : null;
        if (isOrderDestination(destination)) {
            throw new MessageDeliveryException(message, "Direct client SEND to order chat topic is not allowed");
        }
    }

    public void authorizeSubscribe(Message<?> message, StompHeaderAccessor accessor) {
        String destination = accessor != null ? accessor.getDestination() : null;
        if (destination == null) {
            throw new MessageDeliveryException(message, "Subscription destination not allowed: null");
        }

        Matcher matcher = ORDER_CHAT_TOPIC_PATTERN.matcher(destination);
        if (!matcher.matches()) {
            throw new MessageDeliveryException(message, "Invalid order chat subscription destination: " + destination);
        }

        Principal principal = accessor.getUser();
        if (!(principal instanceof Authentication auth)
                || !(auth.getPrincipal() instanceof CustomUserDetails userDetails)) {
            throw new MessageDeliveryException(message, "Authentication is required to subscribe to order chat");
        }

        if (userDetails.isBanned()) {
            throw new MessageDeliveryException(message, "Banned account cannot subscribe to order chat");
        }

        User dbUser = userRepository.findById(userDetails.getId()).orElse(null);
        if (dbUser == null || dbUser.isBanned()) {
            throw new MessageDeliveryException(message, "Banned or nonexistent account cannot subscribe to order chat");
        }

        Long orderId;
        try {
            orderId = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException ex) {
            throw new MessageDeliveryException(message, "Invalid order id in destination: " + destination, ex);
        }

        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            throw new MessageDeliveryException(message, "Order not found for chat subscription");
        }

        if (!orderAccessPolicy.canViewChat(order, CurrentUser.of(userDetails))) {
            throw new MessageDeliveryException(message, "Forbidden subscription to order chat");
        }
    }
}
