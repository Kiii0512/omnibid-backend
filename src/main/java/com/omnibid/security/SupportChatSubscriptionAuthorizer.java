package com.omnibid.security;

import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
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
public class SupportChatSubscriptionAuthorizer {

    private static final String SUPPORT_TOPIC_ROOT = "/topic/support";
    private static final String SUPPORT_TOPIC_PREFIX = "/topic/support/";
    private static final String ADMIN_TOPIC_ROOT = "/topic/admin";
    private static final String ADMIN_TOPIC_PREFIX = "/topic/admin/";
    private static final String ADMIN_SUPPORT_INBOX_DESTINATION = "/topic/admin/support-inbox";
    private static final Pattern SUPPORT_USER_TOPIC_PATTERN = Pattern.compile("^/topic/support/users/(\\d+)$");

    private final UserRepository userRepository;

    public boolean isSupportDestination(String destination) {
        if (destination == null) {
            return false;
        }
        return SUPPORT_TOPIC_ROOT.equals(destination)
                || destination.startsWith(SUPPORT_TOPIC_PREFIX)
                || ADMIN_TOPIC_ROOT.equals(destination)
                || destination.startsWith(ADMIN_TOPIC_PREFIX);
    }

    public void authorizeSend(Message<?> message, StompHeaderAccessor accessor) {
        String destination = accessor != null ? accessor.getDestination() : null;
        if (isSupportDestination(destination)) {
            throw new MessageDeliveryException(message, "Direct client SEND to support/admin topic is not allowed");
        }
    }

    public void authorizeSubscribe(Message<?> message, StompHeaderAccessor accessor) {
        String destination = accessor != null ? accessor.getDestination() : null;
        if (destination == null) {
            throw new MessageDeliveryException(message, "Subscription destination not allowed: null");
        }

        boolean isAdminInbox = ADMIN_SUPPORT_INBOX_DESTINATION.equals(destination);
        Matcher userTopicMatcher = isAdminInbox ? null : SUPPORT_USER_TOPIC_PATTERN.matcher(destination);
        if (!isAdminInbox && !userTopicMatcher.matches()) {
            throw new MessageDeliveryException(message, "Invalid support chat subscription destination: " + destination);
        }

        Principal principal = accessor.getUser();
        if (!(principal instanceof Authentication auth)
                || !(auth.getPrincipal() instanceof CustomUserDetails userDetails)) {
            throw new MessageDeliveryException(message, "Authentication is required to subscribe to support chat");
        }

        if (userDetails.isBanned()) {
            throw new MessageDeliveryException(message, "Banned account cannot subscribe to support chat");
        }

        User dbUser = userRepository.findById(userDetails.getId()).orElse(null);
        if (dbUser == null || dbUser.isBanned()) {
            throw new MessageDeliveryException(message, "Banned or nonexistent account cannot subscribe to support chat");
        }

        boolean isAdmin = userDetails.getRole() == UserRole.ADMIN && dbUser.getRole() == UserRole.ADMIN;
        if (isAdminInbox) {
            if (!isAdmin) {
                throw new MessageDeliveryException(message, "Only ADMIN can subscribe to admin support inbox");
            }
            return;
        }

        Long targetUserId;
        try {
            targetUserId = Long.parseLong(userTopicMatcher.group(1));
        } catch (NumberFormatException ex) {
            throw new MessageDeliveryException(message, "Invalid user id in destination: " + destination, ex);
        }

        if (!isAdmin && !dbUser.getId().equals(targetUserId)) {
            throw new MessageDeliveryException(message, "Forbidden subscription to another user's support chat");
        }
    }
}
