package com.omnibid.security;

import com.omnibid.entity.Order;
import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.OrderRepository;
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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderChatSubscriptionAuthorizerTest {

    @Mock private OrderRepository orderRepository;
    @Mock private UserRepository userRepository;

    private OrderChatSubscriptionAuthorizer authorizer;
    private Order order;

    @BeforeEach
    void setUp() {
        authorizer = new OrderChatSubscriptionAuthorizer(orderRepository, userRepository, new OrderAccessPolicy());
        order = Order.builder().id(10L).buyerId(1L).sellerId(2L).build();
    }

    @Test
    @DisplayName("SUBSCRIBE: cho phép buyerId, sellerId và ADMIN hợp lệ; chặn người ngoài, chưa đăng nhập, BANNED")
    void subscribe_AuthorizesValidPartiesAndRejectsUnauthorized() {
        User buyer = User.builder().id(1L).email("b@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build();
        User seller = User.builder().id(2L).email("s@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build();
        User admin = User.builder().id(9L).email("a@omnibid.local").role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
        User outsider = User.builder().id(3L).email("o@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build();
        User bannedBuyer = User.builder().id(1L).email("b@omnibid.local").role(UserRole.USER).status(UserStatus.BANNED).build();

        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(userRepository.findById(1L)).thenReturn(Optional.of(buyer));
        when(userRepository.findById(2L)).thenReturn(Optional.of(seller));
        when(userRepository.findById(9L)).thenReturn(Optional.of(admin));
        when(userRepository.findById(3L)).thenReturn(Optional.of(outsider));

        // Valid buyer, seller, admin
        assertThatCode(() -> invokeSubscribe("/topic/orders/10/chat", buyer)).doesNotThrowAnyException();
        assertThatCode(() -> invokeSubscribe("/topic/orders/10/chat", seller)).doesNotThrowAnyException();
        assertThatCode(() -> invokeSubscribe("/topic/orders/10/chat", admin)).doesNotThrowAnyException();

        // Anonymous rejected
        assertThatThrownBy(() -> invokeSubscribe("/topic/orders/10/chat", null))
                .isInstanceOf(MessageDeliveryException.class);

        // Outsider rejected
        assertThatThrownBy(() -> invokeSubscribe("/topic/orders/10/chat", outsider))
                .isInstanceOf(MessageDeliveryException.class);

        // Banned user in principal rejected
        assertThatThrownBy(() -> invokeSubscribe("/topic/orders/10/chat", bannedBuyer))
                .isInstanceOf(MessageDeliveryException.class);

        // User banned in DB after WS connect rejected
        when(userRepository.findById(1L)).thenReturn(Optional.of(bannedBuyer));
        assertThatThrownBy(() -> invokeSubscribe("/topic/orders/10/chat", buyer))
                .isInstanceOf(MessageDeliveryException.class);

        // Nonexistent order rejected
        when(userRepository.findById(2L)).thenReturn(Optional.of(seller));
        when(orderRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> invokeSubscribe("/topic/orders/999/chat", seller))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    @DisplayName("SUBSCRIBE: chặn mọi wildcard và destination sai regex dưới /topic/orders/**")
    void subscribe_RejectsWildcardsAndMalformedDestinations() {
        User admin = User.builder().id(9L).email("a@omnibid.local").role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
        List<String> invalidDestinations = List.of(
                "/topic/orders",
                "/topic/orders/*",
                "/topic/orders/*/chat",
                "/topic/orders/#/chat",
                "/topic/orders/10/chat/extra",
                "/topic/orders/abc/chat",
                "/topic/orders/10"
        );
        for (String dest : invalidDestinations) {
            assertThatThrownBy(() -> invokeSubscribe(dest, admin))
                    .as("Destination %s phải bị từ chối", dest)
                    .isInstanceOf(MessageDeliveryException.class);
        }
    }

    @Test
    @DisplayName("SEND: từ chối client gửi trực tiếp vào /topic/orders/**")
    void send_RejectsDirectClientSendToOrderTopic() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/topic/orders/10/chat");
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> authorizer.authorizeSend(msg, accessor))
                .isInstanceOf(MessageDeliveryException.class);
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
