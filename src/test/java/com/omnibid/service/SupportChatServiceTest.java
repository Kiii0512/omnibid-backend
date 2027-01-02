package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.admin.AdminSupportConversationsResponse;
import com.omnibid.dto.admin.AdminSupportUserSearchItem;
import com.omnibid.dto.chat.MarkSupportChatReadResponse;
import com.omnibid.dto.chat.SendSupportChatMessageRequest;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.dto.websocket.SupportChatEvent;
import com.omnibid.entity.SupportChatMessage;
import com.omnibid.entity.SupportConversation;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.SupportChatEventType;
import com.omnibid.enums.SupportChatSenderRole;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.SupportChatMessageRepository;
import com.omnibid.repository.SupportConversationRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.impl.AdminSupportChatServiceImpl;
import com.omnibid.service.impl.SupportChatServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportChatServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");

    @Mock private SupportConversationRepository conversationRepository;
    @Mock private SupportChatMessageRepository messageRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private NotificationService notificationService;
    @Mock private SupportChatWebSocketPublisher webSocketPublisher;

    private SupportChatServiceImpl userService;
    private AdminSupportChatServiceImpl adminService;
    private AppProperties appProperties;
    private Clock fixedClock;

    private User normalUser;
    private User bannedUser;
    private User adminOne;
    private User adminTwo;
    private CurrentUser userPrincipal;
    private CurrentUser adminPrincipal;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);

        userService = new SupportChatServiceImpl(
                conversationRepository, messageRepository, userRepository,
                notificationRepository, notificationService, webSocketPublisher,
                appProperties, fixedClock
        );
        adminService = new AdminSupportChatServiceImpl(
                conversationRepository, messageRepository, userRepository,
                notificationRepository, notificationService, webSocketPublisher,
                appProperties, fixedClock
        );

        normalUser = User.builder().id(10L).fullName("Nguyễn Văn A").email("user@omnibid.local")
                .role(UserRole.USER).status(UserStatus.ACTIVE).build();
        bannedUser = User.builder().id(11L).fullName("Trần Bị Khóa").email("banned@omnibid.local")
                .role(UserRole.USER).status(UserStatus.BANNED).build();
        adminOne = User.builder().id(1L).fullName("Admin Một").email("admin1@omnibid.local")
                .role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();
        adminTwo = User.builder().id(2L).fullName("Admin Hai").email("admin2@omnibid.local")
                .role(UserRole.ADMIN).status(UserStatus.ACTIVE).build();

        userPrincipal = new CurrentUser(10L, false);
        adminPrincipal = new CurrentUser(1L, true);
    }

    @Test
    @DisplayName("GET thread khi chưa từng nhắn trả virtual rỗng (conversationId=null) và không ghi DB")
    void getThread_NoConversation_ReturnsVirtualEmptyWithoutCreatingRow() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(normalUser));
        when(conversationRepository.findByUserId(10L)).thenReturn(Optional.empty());

        SupportChatThreadResponse userView = userService.getMyThread(userPrincipal, null, 50);
        SupportChatThreadResponse adminView = adminService.getUserThread(adminPrincipal, 10L, null, 50);

        assertThat(userView.conversationId()).isNull();
        assertThat(userView.userId()).isEqualTo(10L);
        assertThat(userView.userName()).isEqualTo("Nguyễn Văn A");
        assertThat(userView.userStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(userView.messages()).isEmpty();
        assertThat(userView.totalCount()).isZero();
        assertThat(userView.unreadCount()).isZero();
        assertThat(userView.hasMore()).isFalse();

        assertThat(adminView.conversationId()).isNull();
        assertThat(adminView.messages()).isEmpty();
        verify(conversationRepository, never()).saveAndFlush(any());
        verify(conversationRepository, never()).save(any());
    }

    @Test
    @DisplayName("User gửi tin: lazy-create conversation, xử lý race UNIQUE an toàn và khử trùng notification cho active ADMINs")
    void userSendMessage_RaceSafeLazyCreateAndDedupAdminNotifications() {
        SupportConversation racedConv = SupportConversation.builder().id(50L).userId(10L).createdAt(NOW).build();
        when(userRepository.findById(10L)).thenReturn(Optional.of(normalUser));
        when(conversationRepository.findByUserId(10L))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(racedConv));
        when(conversationRepository.saveAndFlush(any(SupportConversation.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate uk_support_conv_user"));
        when(messageRepository.saveAndFlush(any(SupportChatMessage.class))).thenAnswer(inv -> {
            SupportChatMessage msg = inv.getArgument(0);
            msg.setId(501L);
            msg.setCreatedAt(NOW);
            return msg;
        });
        when(userRepository.findByRoleAndStatus(UserRole.ADMIN, UserStatus.ACTIVE))
                .thenReturn(List.of(adminOne, adminTwo));
        when(notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                1L, NotificationType.SUPPORT_CHAT_MESSAGE, "SUPPORT_CONVERSATION", 10L
        )).thenReturn(true);
        when(notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                2L, NotificationType.SUPPORT_CHAT_MESSAGE, "SUPPORT_CONVERSATION", 10L
        )).thenReturn(false);

        SupportChatMessageResponse res = userService.sendMyMessage(
                userPrincipal, new SendSupportChatMessageRequest("  Cần hỗ trợ đơn hàng  ")
        );

        assertThat(res.id()).isEqualTo(501L);
        assertThat(res.conversationId()).isEqualTo(50L);
        assertThat(res.senderRole()).isEqualTo(SupportChatSenderRole.USER);
        assertThat(res.content()).isEqualTo("Cần hỗ trợ đơn hàng");
        assertThat(racedConv.getLastMessageId()).isEqualTo(501L);
        assertThat(racedConv.getLastMessageAt()).isEqualTo(NOW);

        ArgumentCaptor<SupportChatEvent> eventCaptor = ArgumentCaptor.forClass(SupportChatEvent.class);
        verify(webSocketPublisher).publish(eventCaptor.capture());
        assertThat(eventCaptor.getValue().type()).isEqualTo(SupportChatEventType.MESSAGE_SENT);
        assertThat(eventCaptor.getValue().userId()).isEqualTo(10L);

        verify(notificationService, never()).notify(eq(1L), any(), any(), any(), any(), any());
        verify(notificationService, times(1)).notify(
                eq(2L), eq(NotificationType.SUPPORT_CHAT_MESSAGE), any(), any(),
                eq("SUPPORT_CONVERSATION"), eq(10L)
        );
    }

    @Test
    @DisplayName("Admin không thể tự nhắn cho chính mình (400), nhưng được nhắn cho user BANNED và khử trùng notification")
    void adminSendMessage_RejectsSelfAndAllowsBannedUser() {
        assertThatThrownBy(() -> adminService.sendMessageToUser(
                adminPrincipal, 1L, new SendSupportChatMessageRequest("Tự nhắn")
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        SupportConversation createdConv = SupportConversation.builder().id(60L).userId(11L).createdAt(NOW).build();
        when(userRepository.findById(11L)).thenReturn(Optional.of(bannedUser));
        when(userRepository.findById(1L)).thenReturn(Optional.of(adminOne));
        when(conversationRepository.findByUserId(11L)).thenReturn(Optional.empty());
        when(conversationRepository.saveAndFlush(any(SupportConversation.class))).thenReturn(createdConv);
        when(messageRepository.saveAndFlush(any(SupportChatMessage.class))).thenAnswer(inv -> {
            SupportChatMessage msg = inv.getArgument(0);
            msg.setId(601L);
            msg.setCreatedAt(NOW);
            return msg;
        });
        when(notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                11L, NotificationType.SUPPORT_CHAT_MESSAGE, "SUPPORT_CONVERSATION", 11L
        )).thenReturn(false);

        SupportChatMessageResponse res = adminService.sendMessageToUser(
                adminPrincipal, 11L, new SendSupportChatMessageRequest("Thông báo lý do khóa tài khoản")
        );

        assertThat(res.senderRole()).isEqualTo(SupportChatSenderRole.ADMIN);
        assertThat(res.senderName()).isEqualTo("Admin Một");
        verify(notificationService).notify(
                eq(11L), eq(NotificationType.SUPPORT_CHAT_MESSAGE), any(), any(),
                eq("SUPPORT_CONVERSATION"), eq(11L)
        );
    }

    @Test
    @DisplayName("Unread count tách biệt USER/ADMIN và markRead chỉ đánh dấu tin của đối phương")
    void unreadCountsAndMarkRead_SeparatedBySenderRole() {
        SupportConversation conv = SupportConversation.builder().id(70L).userId(10L).createdAt(NOW).build();
        when(userRepository.findById(10L)).thenReturn(Optional.of(normalUser));
        when(conversationRepository.findByUserId(10L)).thenReturn(Optional.of(conv));
        when(messageRepository.findLatestByConversationId(eq(70L), any(Pageable.class))).thenReturn(List.of());
        when(messageRepository.countByConversationId(70L)).thenReturn(5L);
        when(messageRepository.countByConversationIdAndSenderRoleAndReadAtIsNull(70L, SupportChatSenderRole.ADMIN))
                .thenReturn(2L);
        when(messageRepository.countByConversationIdAndSenderRoleAndReadAtIsNull(70L, SupportChatSenderRole.USER))
                .thenReturn(3L);

        SupportChatThreadResponse userThread = userService.getMyThread(userPrincipal, null, 20);
        SupportChatThreadResponse adminThread = adminService.getUserThread(adminPrincipal, 10L, null, 20);
        assertThat(userThread.unreadCount()).isEqualTo(2L);
        assertThat(adminThread.unreadCount()).isEqualTo(3L);

        when(messageRepository.markUnreadAsReadBySenderRole(70L, SupportChatSenderRole.ADMIN, NOW)).thenReturn(2);
        MarkSupportChatReadResponse userRead = userService.markMyRead(userPrincipal);
        assertThat(userRead.updatedCount()).isEqualTo(2);

        when(messageRepository.markUnreadAsReadBySenderRole(70L, SupportChatSenderRole.USER, NOW)).thenReturn(0);
        MarkSupportChatReadResponse adminRead = adminService.markUserMessagesRead(adminPrincipal, 10L);
        assertThat(adminRead.updatedCount()).isZero();

        ArgumentCaptor<SupportChatEvent> eventCaptor = ArgumentCaptor.forClass(SupportChatEvent.class);
        verify(webSocketPublisher, times(1)).publish(eventCaptor.capture());
        assertThat(eventCaptor.getValue().type()).isEqualTo(SupportChatEventType.MESSAGES_READ);
        assertThat(eventCaptor.getValue().readerRole()).isEqualTo(SupportChatSenderRole.USER);
    }

    @Test
    @DisplayName("Admin getConversations tính tổng chưa đọc toàn cục trước filter/keyword và searchUsers trả cả user chưa nhắn")
    void adminConversationsAndSearchUsers_BatchWithoutNPlusOne() {
        SupportConversation c1 = SupportConversation.builder()
                .id(101L).userId(10L).lastMessageId(1001L).lastMessageAt(NOW).createdAt(NOW).build();
        SupportConversation c2 = SupportConversation.builder()
                .id(102L).userId(11L).lastMessageId(1002L).lastMessageAt(NOW.minusSeconds(60)).createdAt(NOW).build();
        SupportChatMessage m1 = SupportChatMessage.builder()
                .id(1001L).conversationId(101L).senderId(10L).senderRole(SupportChatSenderRole.USER)
                .content("Xin chào admin").createdAt(NOW).build();
        SupportChatMessage m2 = SupportChatMessage.builder()
                .id(1002L).conversationId(102L).senderId(1L).senderRole(SupportChatSenderRole.ADMIN)
                .content("Đã xử lý").createdAt(NOW.minusSeconds(60)).build();

        when(conversationRepository.findAllOrderedByActivity()).thenReturn(List.of(c1, c2));
        when(userRepository.findAllById(anyCollection())).thenReturn(List.of(normalUser, bannedUser));
        when(messageRepository.findAllById(anyCollection())).thenReturn(List.of(m1, m2));
        when(messageRepository.countUnreadByConversationIdsAndSenderRole(anyCollection(), eq(SupportChatSenderRole.USER)))
                .thenReturn(List.<Object[]>of(new Object[]{101L, 4L}));

        AdminSupportConversationsResponse res = adminService.getConversations(adminPrincipal, "unread", "không khớp", 30);
        assertThat(res.totalUnreadMessages()).isEqualTo(4L);
        assertThat(res.totalUnreadConversations()).isEqualTo(1L);
        assertThat(res.conversations()).isEmpty();

        AdminSupportConversationsResponse allRes = adminService.getConversations(adminPrincipal, "all", null, 30);
        assertThat(allRes.conversations()).hasSize(2);
        assertThat(allRes.conversations().get(0).unreadCount()).isEqualTo(4L);
        assertThat(allRes.conversations().get(0).lastMessageContent()).isEqualTo("Xin chào admin");

        User freshUser = User.builder().id(12L).fullName("Chưa Nhắn Bao Giờ").email("fresh@omnibid.local")
                .role(UserRole.USER).status(UserStatus.ACTIVE).build();
        when(userRepository.searchUsersForSupportChat(eq(1L), eq(null), eq("fresh"), any(Pageable.class)))
                .thenReturn(List.of(freshUser, normalUser));
        when(conversationRepository.findByUserIdIn(List.of(12L, 10L))).thenReturn(List.of(c1));
        when(messageRepository.countUnreadByConversationIdsAndSenderRole(List.of(101L), SupportChatSenderRole.USER))
                .thenReturn(List.<Object[]>of(new Object[]{101L, 4L}));

        List<AdminSupportUserSearchItem> users = adminService.searchUsers(adminPrincipal, "fresh", 15);
        assertThat(users).hasSize(2);
        assertThat(users.get(0).userId()).isEqualTo(12L);
        assertThat(users.get(0).conversationId()).isNull();
        assertThat(users.get(0).unreadCount()).isZero();
        assertThat(users.get(1).conversationId()).isEqualTo(101L);
        assertThat(users.get(1).unreadCount()).isEqualTo(4L);
        verifyNoInteractions(notificationService);
    }
}
