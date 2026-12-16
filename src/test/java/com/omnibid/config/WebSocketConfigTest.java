package com.omnibid.config;

import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.security.JwtClaims;
import com.omnibid.security.JwtTokenProvider;
import com.omnibid.security.UserDetailsServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WebSocketConfigTest {

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private UserDetailsServiceImpl userDetailsService;

    @Mock
    private AuctionRepository auctionRepository;

    @Mock
    private MessageBrokerRegistry messageBrokerRegistry;

    @Mock
    private ChannelRegistration channelRegistration;

    @Mock
    private MessageChannel messageChannel;

    private final AppProperties appProperties = new AppProperties();

    @Test
    @DisplayName("Cấu hình Message Broker mở /topic, /queue, /app và /user")
    void configureMessageBroker_ConfiguresTopicQueueAppAndUserPrefixes() {
        WebSocketConfig config = new WebSocketConfig(jwtTokenProvider, userDetailsService, auctionRepository, appProperties);

        config.configureMessageBroker(messageBrokerRegistry);

        verify(messageBrokerRegistry).enableSimpleBroker("/topic", "/queue");
        verify(messageBrokerRegistry).setApplicationDestinationPrefixes("/app");
        verify(messageBrokerRegistry).setUserDestinationPrefix("/user");
    }

    @Test
    @DisplayName("ChannelInterceptor xác thực JWT (userId + ver) khi CONNECT và chặn mọi SEND")
    void channelInterceptor_AuthenticatesOnConnectAndBlocksSend() {
        WebSocketConfig config = new WebSocketConfig(jwtTokenProvider, userDetailsService, auctionRepository, appProperties);

        ArgumentCaptor<ChannelInterceptor> captor = ArgumentCaptor.forClass(ChannelInterceptor.class);
        config.configureClientInboundChannel(channelRegistration);
        verify(channelRegistration).interceptors(captor.capture());

        ChannelInterceptor interceptor = captor.getValue();
        assertNotNull(interceptor);

        String token = "valid-token";
        User user = User.builder()
                .id(2L)
                .email("test@example.com")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .tokenVersion(1)
                .build();
        CustomUserDetails userDetails = new CustomUserDetails(user);

        when(jwtTokenProvider.parse(token)).thenReturn(new JwtClaims(2L, UserRole.USER, 1, Instant.now().plusSeconds(3600)));
        when(userDetailsService.loadUserById(2L)).thenReturn(userDetails);

        StompHeaderAccessor connectAccessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        connectAccessor.addNativeHeader("Authorization", "Bearer " + token);
        connectAccessor.setLeaveMutable(true);
        Message<byte[]> connectMsg = MessageBuilder.createMessage(new byte[0], connectAccessor.getMessageHeaders());

        Message<?> processed = interceptor.preSend(connectMsg, messageChannel);
        assertNotNull(processed);

        StompHeaderAccessor processedAccessor = StompHeaderAccessor.wrap(processed);
        Authentication auth = (Authentication) processedAccessor.getUser();
        assertNotNull(auth);
        assertEquals("test@example.com", auth.getName());

        StompHeaderAccessor sendAccessor = StompHeaderAccessor.create(StompCommand.SEND);
        sendAccessor.setDestination("/app/bid");
        Message<byte[]> sendMsg = MessageBuilder.createMessage(new byte[0], sendAccessor.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(sendMsg, messageChannel));
    }

    @Test
    @DisplayName("SUBSCRIBE /user/queue/notifications: chỉ cho user đã xác thực, chặn ẩn danh và chặn giả mạo user khác")
    void channelInterceptor_UserNotificationSubscriptionSecurity() {
        WebSocketConfig config = new WebSocketConfig(jwtTokenProvider, userDetailsService, auctionRepository, appProperties);
        ArgumentCaptor<ChannelInterceptor> captor = ArgumentCaptor.forClass(ChannelInterceptor.class);
        config.configureClientInboundChannel(channelRegistration);
        verify(channelRegistration).interceptors(captor.capture());
        ChannelInterceptor interceptor = captor.getValue();

        User normalUser = User.builder().id(2L).email("u@e.com").role(UserRole.USER).status(UserStatus.ACTIVE).build();
        CustomUserDetails normalDetails = new CustomUserDetails(normalUser);
        Authentication normalAuth = new UsernamePasswordAuthenticationToken(normalDetails, null, normalDetails.getAuthorities());

        // Authenticated user subscribing to own /user/queue/notifications -> allowed
        StompHeaderAccessor ownSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        ownSub.setDestination("/user/queue/notifications");
        ownSub.setUser(normalAuth);
        assertNotNull(interceptor.preSend(MessageBuilder.createMessage(new byte[0], ownSub.getMessageHeaders()), messageChannel));

        // Anonymous subscribing to /user/queue/notifications -> rejected
        StompHeaderAccessor anonSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        anonSub.setDestination("/user/queue/notifications");
        assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], anonSub.getMessageHeaders()), messageChannel));

        // Spoofing another user's queue -> rejected
        StompHeaderAccessor spoofSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        spoofSub.setDestination("/user/victim@e.com/queue/notifications");
        spoofSub.setUser(normalAuth);
        assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], spoofSub.getMessageHeaders()), messageChannel));

        // Direct /queue/notifications without /user prefix -> rejected
        StompHeaderAccessor rawQueueSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        rawQueueSub.setDestination("/queue/notifications");
        rawQueueSub.setUser(normalAuth);
        assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], rawQueueSub.getMessageHeaders()), messageChannel));
    }

    @Test
    @DisplayName("SUBSCRIBE phiên của sản phẩm HIDDEN: USER bị chặn, phiên thường được phép, ADMIN được phép (MED-03)")
    void channelInterceptor_SubscribeChecksHiddenProductVisibility() {
        WebSocketConfig config = new WebSocketConfig(jwtTokenProvider, userDetailsService, auctionRepository, appProperties);
        ArgumentCaptor<ChannelInterceptor> captor = ArgumentCaptor.forClass(ChannelInterceptor.class);
        config.configureClientInboundChannel(channelRegistration);
        verify(channelRegistration).interceptors(captor.capture());
        ChannelInterceptor interceptor = captor.getValue();

        User normalUser = User.builder().id(2L).email("u@e.com").role(UserRole.USER).status(UserStatus.ACTIVE).build();
        CustomUserDetails normalDetails = new CustomUserDetails(normalUser);
        Authentication normalAuth = new UsernamePasswordAuthenticationToken(normalDetails, null, normalDetails.getAuthorities());

        User adminUser = User.builder().id(9L).email("a@e.com").role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
        CustomUserDetails adminDetails = new CustomUserDetails(adminUser);
        Authentication adminAuth = new UsernamePasswordAuthenticationToken(adminDetails, null, adminDetails.getAuthorities());

        when(auctionRepository.isPubliclyVisible(55L)).thenReturn(false);
        StompHeaderAccessor hiddenSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        hiddenSub.setDestination("/topic/auctions/55");
        hiddenSub.setUser(normalAuth);
        Message<byte[]> hiddenMsg = MessageBuilder.createMessage(new byte[0], hiddenSub.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(hiddenMsg, messageChannel));

        when(auctionRepository.isPubliclyVisible(77L)).thenReturn(true);
        StompHeaderAccessor okSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        okSub.setDestination("/topic/auctions/77");
        okSub.setUser(normalAuth);
        Message<byte[]> okMsg = MessageBuilder.createMessage(new byte[0], okSub.getMessageHeaders());
        assertNotNull(interceptor.preSend(okMsg, messageChannel));

        StompHeaderAccessor adminSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        adminSub.setDestination("/topic/auctions/55");
        adminSub.setUser(adminAuth);
        Message<byte[]> adminMsg = MessageBuilder.createMessage(new byte[0], adminSub.getMessageHeaders());
        assertNotNull(interceptor.preSend(adminMsg, messageChannel));
    }
}
