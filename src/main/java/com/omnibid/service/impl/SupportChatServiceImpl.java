package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.ChatAttachmentResponse;
import com.omnibid.dto.chat.MarkSupportChatReadResponse;
import com.omnibid.dto.chat.SendSupportChatMessageRequest;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.dto.websocket.SupportChatEvent;
import com.omnibid.entity.SupportChatMessage;
import com.omnibid.entity.SupportConversation;
import com.omnibid.entity.User;
import com.omnibid.enums.ChatAttachmentScope;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.SupportChatSenderRole;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.SupportChatMessageRepository;
import com.omnibid.repository.SupportConversationRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.ChatAttachmentService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.SupportChatService;
import com.omnibid.service.SupportChatSupport;
import com.omnibid.service.SupportChatWebSocketPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class SupportChatServiceImpl implements SupportChatService {

    private final SupportConversationRepository conversationRepository;
    private final SupportChatMessageRepository messageRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;
    private final SupportChatWebSocketPublisher webSocketPublisher;
    private final ChatAttachmentService chatAttachmentService;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public SupportChatServiceImpl(
            SupportConversationRepository conversationRepository,
            SupportChatMessageRepository messageRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository,
            NotificationService notificationService,
            SupportChatWebSocketPublisher webSocketPublisher,
            ChatAttachmentService chatAttachmentService,
            AppProperties appProperties,
            Clock clock
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
        this.notificationService = notificationService;
        this.webSocketPublisher = webSocketPublisher;
        this.chatAttachmentService = chatAttachmentService;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public SupportChatServiceImpl(
            SupportConversationRepository conversationRepository,
            SupportChatMessageRepository messageRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository,
            NotificationService notificationService,
            SupportChatWebSocketPublisher webSocketPublisher,
            AppProperties appProperties,
            Clock clock
    ) {
        this(conversationRepository, messageRepository, userRepository, notificationRepository,
                notificationService, webSocketPublisher, null, appProperties, clock);
    }

    @Override
    @Transactional(readOnly = true)
    public SupportChatThreadResponse getMyThread(CurrentUser currentUser, Long beforeId, Integer size) {
        User user = loadUser(currentUser.id());
        SupportConversation conversation = conversationRepository.findByUserId(user.getId()).orElse(null);
        return SupportChatSupport.buildThread(
                user,
                conversation,
                SupportChatSenderRole.ADMIN,
                beforeId,
                size,
                messageRepository,
                userRepository,
                chatAttachmentService,
                appProperties
        );
    }

    @Override
    @Transactional
    public SupportChatMessageResponse sendMyMessage(CurrentUser currentUser, SendSupportChatMessageRequest request) {
        User sender = loadUser(currentUser.id());
        List<Long> attachmentIds = request != null ? request.attachmentIds() : null;
        boolean hasAttachments = attachmentIds != null && !attachmentIds.isEmpty();
        String trimmed = SupportChatSupport.validateAndTrimContent(
                request != null ? request.content() : null,
                hasAttachments,
                appProperties.getChat().getMaxMessageLength()
        );

        SupportConversation conversation = SupportChatSupport.getOrCreateConversation(
                conversationRepository, sender.getId()
        );

        SupportChatMessage saved = messageRepository.saveAndFlush(SupportChatMessage.builder()
                .conversationId(conversation.getId())
                .senderId(sender.getId())
                .senderRole(SupportChatSenderRole.USER)
                .content(trimmed)
                .build());

        List<ChatAttachmentResponse> attachments = (hasAttachments && chatAttachmentService != null)
                ? chatAttachmentService.claimAndAttach(
                        currentUser, ChatAttachmentScope.SUPPORT, sender.getId(), attachmentIds, saved.getId()
                )
                : List.of();

        Instant activityAt = saved.getCreatedAt() != null ? saved.getCreatedAt() : Instant.now(clock);
        conversation.setLastMessageId(saved.getId());
        conversation.setLastMessageAt(activityAt);
        conversationRepository.save(conversation);

        SupportChatMessageResponse response = SupportChatSupport.toMessageResponse(
                saved, sender.getFullName(), sender.getAvatarUrl(), attachments
        );
        webSocketPublisher.publish(SupportChatEvent.messageSent(sender.getId(), conversation.getId(), response));

        String preview = !trimmed.isEmpty()
                ? trimmed
                : ChatAttachmentService.formatImagePreview(attachments.size());
        notifyActiveAdmins(sender, preview);

        return response;
    }

    @Override
    @Transactional
    public MarkSupportChatReadResponse markMyRead(CurrentUser currentUser) {
        Instant now = Instant.now(clock);
        SupportConversation conversation = conversationRepository.findByUserId(currentUser.id()).orElse(null);
        if (conversation == null) {
            return new MarkSupportChatReadResponse(0, now);
        }

        int updatedCount = messageRepository.markUnreadAsReadBySenderRole(
                conversation.getId(), SupportChatSenderRole.ADMIN, now
        );

        if (updatedCount > 0) {
            webSocketPublisher.publish(SupportChatEvent.messagesRead(
                    currentUser.id(),
                    conversation.getId(),
                    SupportChatSenderRole.USER,
                    currentUser.id(),
                    now,
                    updatedCount
            ));
        }

        return new MarkSupportChatReadResponse(updatedCount, now);
    }

    private User loadUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
    }

    private void notifyActiveAdmins(User sender, String preview) {
        List<User> activeAdmins = userRepository.findByRoleAndStatus(UserRole.ADMIN, UserStatus.ACTIVE);
        if (activeAdmins == null || activeAdmins.isEmpty()) {
            return;
        }
        String title = NotificationTemplates.supportChatFromUserTitle(sender.getFullName());
        String body = NotificationTemplates.supportChatMessageContent(sender.getFullName(), preview);
        for (User admin : activeAdmins) {
            if (admin.getId() == null || admin.getId().equals(sender.getId())) {
                continue;
            }
            boolean hasUnread = notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                    admin.getId(),
                    NotificationType.SUPPORT_CHAT_MESSAGE,
                    SupportChatSupport.SUPPORT_CONVERSATION_REF_TYPE,
                    sender.getId()
            );
            if (!hasUnread) {
                notificationService.notify(
                        admin.getId(),
                        NotificationType.SUPPORT_CHAT_MESSAGE,
                        title,
                        body,
                        SupportChatSupport.SUPPORT_CONVERSATION_REF_TYPE,
                        sender.getId()
                );
            }
        }
    }
}
