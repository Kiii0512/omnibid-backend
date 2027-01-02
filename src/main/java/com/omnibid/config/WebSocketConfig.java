package com.omnibid.config;

import com.omnibid.enums.UserRole;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.security.JwtClaims;
import com.omnibid.security.JwtTokenProvider;
import com.omnibid.security.JwtValidationException;
import com.omnibid.security.OrderChatSubscriptionAuthorizer;
import com.omnibid.security.SupportChatSubscriptionAuthorizer;
import com.omnibid.security.UserDetailsServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.security.Principal;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Configuration
@EnableWebSocketMessageBroker
@Order(Ordered.HIGHEST_PRECEDENCE + 99)
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private static final Pattern ALLOWED_AUCTION_TOPIC_PATTERN = Pattern.compile("^/topic/auctions/(\\d+)$");
    private static final String USER_NOTIFICATIONS_SUBSCRIBE_DESTINATION = "/user/queue/notifications";

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsServiceImpl userDetailsService;
    private final AuctionRepository auctionRepository;
    private final AppProperties appProperties;
    private final OrderChatSubscriptionAuthorizer orderChatSubscriptionAuthorizer;
    private final SupportChatSubscriptionAuthorizer supportChatSubscriptionAuthorizer;

    @Autowired
    public WebSocketConfig(
            JwtTokenProvider jwtTokenProvider,
            UserDetailsServiceImpl userDetailsService,
            AuctionRepository auctionRepository,
            AppProperties appProperties,
            OrderChatSubscriptionAuthorizer orderChatSubscriptionAuthorizer,
            SupportChatSubscriptionAuthorizer supportChatSubscriptionAuthorizer
    ) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userDetailsService = userDetailsService;
        this.auctionRepository = auctionRepository;
        this.appProperties = appProperties;
        this.orderChatSubscriptionAuthorizer = orderChatSubscriptionAuthorizer;
        this.supportChatSubscriptionAuthorizer = supportChatSubscriptionAuthorizer;
    }

    public WebSocketConfig(
            JwtTokenProvider jwtTokenProvider,
            UserDetailsServiceImpl userDetailsService,
            AuctionRepository auctionRepository,
            AppProperties appProperties,
            OrderChatSubscriptionAuthorizer orderChatSubscriptionAuthorizer
    ) {
        this(jwtTokenProvider, userDetailsService, auctionRepository, appProperties, orderChatSubscriptionAuthorizer, null);
    }

    public WebSocketConfig(
            JwtTokenProvider jwtTokenProvider,
            UserDetailsServiceImpl userDetailsService,
            AuctionRepository auctionRepository,
            AppProperties appProperties
    ) {
        this(jwtTokenProvider, userDetailsService, auctionRepository, appProperties, null, null);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic", "/queue");
        config.setApplicationDestinationPrefixes("/app");
        config.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] origins = Arrays.stream(appProperties.getCors().getAllowedOrigins().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);

        registry.addEndpoint("/ws")
                .setAllowedOrigins(origins);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null || accessor.getCommand() == null) {
                    return message;
                }

                StompCommand command = accessor.getCommand();
                if (StompCommand.CONNECT.equals(command)) {
                    handleConnect(message, accessor);
                } else if (StompCommand.SUBSCRIBE.equals(command)) {
                    handleSubscribe(message, accessor);
                } else if (StompCommand.SEND.equals(command)) {
                    if (orderChatSubscriptionAuthorizer != null) {
                        orderChatSubscriptionAuthorizer.authorizeSend(message, accessor);
                    }
                    if (supportChatSubscriptionAuthorizer != null) {
                        supportChatSubscriptionAuthorizer.authorizeSend(message, accessor);
                    }
                    throw new MessageDeliveryException(message, "Client SEND frames are not allowed");
                }
                return message;
            }
        });
    }

    private void handleConnect(Message<?> message, StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        if (!StringUtils.hasText(authHeader)) {
            return;
        }
        if (!authHeader.startsWith("Bearer ")) {
            throw new MessageDeliveryException(message, "Invalid Authorization header");
        }
        String token = authHeader.substring(7).trim();
        try {
            JwtClaims claims = jwtTokenProvider.parse(token);
            CustomUserDetails userDetails = userDetailsService.loadUserById(claims.userId());
            if (claims.ver() != userDetails.getTokenVersion()) {
                throw new MessageDeliveryException(message, "JWT token has been invalidated");
            }
            if (userDetails.isBanned()) {
                throw new MessageDeliveryException(message, "Account is banned");
            }
            UsernamePasswordAuthenticationToken auth =
                    new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
            accessor.setUser(auth);
        } catch (JwtValidationException | UsernameNotFoundException ex) {
            throw new MessageDeliveryException(message, "Invalid JWT token", ex);
        }
    }

    private void handleSubscribe(Message<?> message, StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null) {
            throw new MessageDeliveryException(message, "Subscription destination not allowed: null");
        }

        if (USER_NOTIFICATIONS_SUBSCRIBE_DESTINATION.equals(destination)) {
            if (accessor.getUser() == null) {
                throw new MessageDeliveryException(message, "Authentication is required to subscribe to user notifications");
            }
            return;
        }

        if (orderChatSubscriptionAuthorizer != null && orderChatSubscriptionAuthorizer.isOrderDestination(destination)) {
            orderChatSubscriptionAuthorizer.authorizeSubscribe(message, accessor);
            return;
        }

        if (supportChatSubscriptionAuthorizer != null && supportChatSubscriptionAuthorizer.isSupportDestination(destination)) {
            supportChatSubscriptionAuthorizer.authorizeSubscribe(message, accessor);
            return;
        }

        Matcher matcher = ALLOWED_AUCTION_TOPIC_PATTERN.matcher(destination);
        if (!matcher.matches()) {
            throw new MessageDeliveryException(message, "Subscription destination not allowed: " + destination);
        }

        if (isAdminPrincipal(accessor.getUser())) {
            return;
        }

        Long auctionId = Long.parseLong(matcher.group(1));
        if (!auctionRepository.isPubliclyVisible(auctionId)) {
            throw new MessageDeliveryException(message, "Subscription to hidden or nonexistent auction is not allowed");
        }
    }

    private boolean isAdminPrincipal(Principal principal) {
        if (principal instanceof Authentication auth && auth.getPrincipal() instanceof CustomUserDetails details) {
            return details.getRole() == UserRole.ADMIN;
        }
        return false;
    }
}
