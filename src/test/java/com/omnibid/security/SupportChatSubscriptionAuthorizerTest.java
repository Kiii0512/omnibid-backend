package com.omnibid.security;

import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportChatSubscriptionAuthorizerTest {

    @Mock
    private UserRepository userRepository;

    private SupportChatSubscriptionAuthorizer authorizer;

    private User userA;
    private User userB;
    private User bannedUserA;
    private User admin;

    @BeforeEach
    void setUp() {
        authorizer = new SupportChatSubscriptionAuthorizer(userRepository);
        userA = User.builder().id(10L).email("a@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build();
        userB = User.builder().id(20L).email("b@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build();
        bannedUserA = User.builder().id(10L).email("a@omnibid.local").role(UserRole.USER).status(UserStatus.BANNED).build();
        admin = User.builder().id(1L).email("admin@omnibid.local").role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
    }

    @Test
    @DisplayName("SUBSCRIBE /topic/support/users/{id}: cho phép chủ luồng & ADMIN; chặn user khác, ẩn danh và BANNED")
    void subscribeUserTopic_EnforcesOwnerAdminAndNotBanned() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(userA));
        when(userRepository.findById(20L)).thenReturn(Optional.of(userB));
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));

        assertThatCode(() -> invokeSubscribe("/topic/support/users/10", userA)).doesNotThrowAnyException();
        assertThatCode(() -> invokeSubscribe("/topic/support/users/10", admin)).doesNotThrowAnyException();

        assertThatThrownBy(() -> invokeSubscribe("/topic/support/users/20", userA))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> invokeSubscribe("/topic/support/users/10", userB))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> invokeSubscribe("/topic/support/users/10", null))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> invokeSubscribe("/topic/support/users/10", bannedUserA))
                .isInstanceOf(MessageDeliveryException.class);

        when(userRepository.findById(10L)).thenReturn(Optional.of(bannedUserA));
        assertThatThrownBy(() -> invokeSubscribe("/topic/support/users/10", userA))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    @DisplayName("SUBSCRIBE /topic/admin/support-inbox: chỉ cho ADMIN active, chặn USER thường và ẩn danh")
    void subscribeAdminInbox_AllowsOnlyActiveAdmin() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(userRepository.findById(10L)).thenReturn(Optional.of(userA));

        assertThatCode(() -> invokeSubscribe("/topic/admin/support-inbox", admin)).doesNotThrowAnyException();

        assertThatThrownBy(() -> invokeSubscribe("/topic/admin/support-inbox", userA))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> invokeSubscribe("/topic/admin/support-inbox", null))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    @DisplayName("SUBSCRIBE: chặn mọi wildcard, path thừa và destination sai chuẩn dưới /topic/support/** & /topic/admin/**")
    void subscribe_RejectsWildcardsAndMalformedDestinations() {
        List<String> invalid = List.of(
                "/topic/support",
                "/topic/support/*",
                "/topic/support/users/*",
                "/topic/support/users/#",
                "/topic/support/users/10/extra",
                "/topic/support/users/abc",
                "/topic/admin",
                "/topic/admin/*",
                "/topic/admin/support-inbox/extra",
                "/topic/admin/other"
        );
        for (String dest : invalid) {
            assertThat(authorizer.isSupportDestination(dest)).isTrue();
            assertThatThrownBy(() -> invokeSubscribe(dest, admin))
                    .as("Destination %s phải bị từ chối", dest)
                    .isInstanceOf(MessageDeliveryException.class);
        }
    }

    @Test
    @DisplayName("SEND: chặn mọi khung SEND trực tiếp tới /topic/support/** và /topic/admin/**")
    void send_RejectsDirectClientSend() {
        for (String dest : List.of("/topic/support/users/10", "/topic/admin/support-inbox")) {
            StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
            accessor.setDestination(dest);
            Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
            assertThatThrownBy(() -> authorizer.authorizeSend(msg, accessor))
                    .isInstanceOf(MessageDeliveryException.class);
        }
    }

    private void invokeSubscribe(String destination, User user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        if (user != null) {
            CustomUserDetails details = new CustomUserDetails(user);
            accessor.setUser(new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
        }
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        authorizer.authorizeSubscribe(msg, accessor);
    }
}
