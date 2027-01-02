package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.admin.AdminSupportConversationsResponse;
import com.omnibid.dto.admin.AdminSupportConversationsResponse.AdminSupportConversationItem;
import com.omnibid.dto.admin.AdminSupportUserSearchItem;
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
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.SupportChatMessageRepository;
import com.omnibid.repository.SupportConversationRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.ChatAttachmentService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.SupportChatSupport;
import com.omnibid.service.SupportChatWebSocketPublisher;
import com.omnibid.service.admin.AdminSupportChatService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AdminSupportChatServiceImpl implements AdminSupportChatService {

    private static final int DEFAULT_CONVERSATIONS_SIZE = 30;
    private static final int DEFAULT_USER_SEARCH_SIZE = 15;
    private static final int MAX_USER_SEARCH_SIZE = 30;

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
    public AdminSupportChatServiceImpl(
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

    public AdminSupportChatServiceImpl(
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
    public AdminSupportConversationsResponse getConversations(
            CurrentUser admin, String filter, String keyword, Integer size
    ) {
        AdminServiceSupport.requireAdmin(admin);
        String normalizedFilter = normalizeFilter(filter);
        int maxConversations = Math.max(1, appProperties.getChat().getMaxConversations());
        int pageSize = (size == null || size <= 0)
                ? Math.min(DEFAULT_CONVERSATIONS_SIZE, maxConversations)
                : Math.min(size, maxConversations);
        String kwLower = (keyword != null && !keyword.isBlank()) ? keyword.trim().toLowerCase(Locale.ROOT) : null;

        List<SupportConversation> allConversations = conversationRepository.findAllOrderedByActivity();
        if (allConversations.isEmpty()) {
            return new AdminSupportConversationsResponse(0L, 0L, List.of());
        }

        List<Long> conversationIds = allConversations.stream().map(SupportConversation::getId).toList();
        Set<Long> userIds = allConversations.stream().map(SupportConversation::getUserId).collect(Collectors.toSet());
        Set<Long> lastMessageIds = allConversations.stream()
                .map(SupportConversation::getLastMessageId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, User> userMap = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        Map<Long, SupportChatMessage> lastMessageMap = lastMessageIds.isEmpty()
                ? Collections.emptyMap()
                : messageRepository.findAllById(lastMessageIds).stream()
                        .collect(Collectors.toMap(SupportChatMessage::getId, Function.identity(), (a, b) -> a));
        Map<Long, Long> unreadMap = SupportChatSupport.toUnreadCountMap(
                messageRepository.countUnreadByConversationIdsAndSenderRole(conversationIds, SupportChatSenderRole.USER)
        );
        List<Long> blankMsgIds = lastMessageMap.values().stream()
                .filter(m -> m.getContent() == null || m.getContent().isBlank())
                .map(SupportChatMessage::getId).toList();
        Map<Long, Long> blankAttCounts = (chatAttachmentService != null && !blankMsgIds.isEmpty())
                ? chatAttachmentService.countBySupportMessageIds(blankMsgIds)
                : Collections.emptyMap();

        long totalUnreadMessages = 0L;
        long totalUnreadConversations = 0L;
        List<AdminSupportConversationItem> filtered = new ArrayList<>();

        for (SupportConversation conv : allConversations) {
            long unreadCount = unreadMap.getOrDefault(conv.getId(), 0L);
            totalUnreadMessages += unreadCount;
            if (unreadCount > 0) {
                totalUnreadConversations++;
            }
            if ("unread".equals(normalizedFilter) && unreadCount <= 0) {
                continue;
            }
            User user = userMap.get(conv.getUserId());
            SupportChatMessage lastMsg = conv.getLastMessageId() != null ? lastMessageMap.get(conv.getLastMessageId()) : null;
            if (kwLower != null && !matchesKeyword(conv, user, lastMsg, kwLower)) {
                continue;
            }
            if (filtered.size() < pageSize) {
                String lastContent = resolveLastContent(lastMsg, blankAttCounts);
                filtered.add(new AdminSupportConversationItem(
                        conv.getId(), conv.getUserId(),
                        user != null ? SupportChatSupport.safeName(user.getFullName()) : "",
                        user != null ? user.getAvatarUrl() : null,
                        user != null ? user.getEmail() : null,
                        user != null ? user.getStatus() : null,
                        lastMsg != null ? lastMsg.getId() : conv.getLastMessageId(),
                        lastContent,
                        lastMsg != null ? lastMsg.getSenderRole() : null,
                        conv.getLastMessageAt(), unreadCount, conv.getCreatedAt()
                ));
            }
        }
        return new AdminSupportConversationsResponse(totalUnreadMessages, totalUnreadConversations, filtered);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdminSupportUserSearchItem> searchUsers(CurrentUser admin, String keyword, Integer size) {
        AdminServiceSupport.requireAdmin(admin);
        int pageSize = (size == null || size <= 0) ? DEFAULT_USER_SEARCH_SIZE : Math.min(size, MAX_USER_SEARCH_SIZE);

        String trimmed = keyword != null ? keyword.trim() : "";
        Long numericId = parsePositiveLongOrNull(trimmed);
        String escapedKeyword = AdminServiceSupport.normalizeKeyword(trimmed);

        List<User> matchedUsers = userRepository.searchUsersForSupportChat(
                admin.id(), numericId, escapedKeyword, PageRequest.of(0, pageSize)
        );
        if (matchedUsers.isEmpty()) {
            return List.of();
        }

        List<Long> userIds = matchedUsers.stream().map(User::getId).toList();
        Map<Long, SupportConversation> convByUserId = conversationRepository.findByUserIdIn(userIds).stream()
                .collect(Collectors.toMap(SupportConversation::getUserId, Function.identity(), (a, b) -> a));
        List<Long> convIds = convByUserId.values().stream().map(SupportConversation::getId).toList();
        Map<Long, Long> unreadByConvId = convIds.isEmpty()
                ? Collections.emptyMap()
                : SupportChatSupport.toUnreadCountMap(
                        messageRepository.countUnreadByConversationIdsAndSenderRole(convIds, SupportChatSenderRole.USER)
                );

        return matchedUsers.stream().map(user -> {
            SupportConversation conv = convByUserId.get(user.getId());
            long unreadCount = conv != null ? unreadByConvId.getOrDefault(conv.getId(), 0L) : 0L;
            return new AdminSupportUserSearchItem(
                    user.getId(), SupportChatSupport.safeName(user.getFullName()), user.getAvatarUrl(),
                    user.getEmail(), user.getRole(), user.getStatus(),
                    conv != null ? conv.getId() : null, unreadCount,
                    conv != null ? conv.getLastMessageAt() : null
            );
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SupportChatThreadResponse getUserThread(CurrentUser admin, Long userId, Long beforeId, Integer size) {
        AdminServiceSupport.requireAdmin(admin);
        User targetUser = loadUser(userId);
        SupportConversation conversation = conversationRepository.findByUserId(userId).orElse(null);
        return SupportChatSupport.buildThread(
                targetUser, conversation, SupportChatSenderRole.USER,
                beforeId, size, messageRepository, userRepository, chatAttachmentService, appProperties
        );
    }

    @Override
    @Transactional
    public SupportChatMessageResponse sendMessageToUser(
            CurrentUser admin, Long userId, SendSupportChatMessageRequest request
    ) {
        AdminServiceSupport.requireAdmin(admin);
        if (admin.id().equals(userId)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Quản trị viên không thể tự nhắn tin hỗ trợ cho chính mình",
                    Map.of("fields", Map.of("userId", "Không thể tự nhắn tin cho chính mình"))
            );
        }

        User targetUser = loadUser(userId);
        User adminUser = loadUser(admin.id());
        List<Long> attachmentIds = request != null ? request.attachmentIds() : null;
        boolean hasAttachments = attachmentIds != null && !attachmentIds.isEmpty();
        String trimmed = SupportChatSupport.validateAndTrimContent(
                request != null ? request.content() : null,
                hasAttachments,
                appProperties.getChat().getMaxMessageLength()
        );

        SupportConversation conversation = SupportChatSupport.getOrCreateConversation(
                conversationRepository, targetUser.getId()
        );

        SupportChatMessage saved = messageRepository.saveAndFlush(SupportChatMessage.builder()
                .conversationId(conversation.getId())
                .senderId(adminUser.getId())
                .senderRole(SupportChatSenderRole.ADMIN)
                .content(trimmed)
                .build());

        List<ChatAttachmentResponse> attachments = (hasAttachments && chatAttachmentService != null)
                ? chatAttachmentService.claimAndAttach(
                        admin, ChatAttachmentScope.SUPPORT, targetUser.getId(), attachmentIds, saved.getId()
                )
                : List.of();

        Instant activityAt = saved.getCreatedAt() != null ? saved.getCreatedAt() : Instant.now(clock);
        conversation.setLastMessageId(saved.getId());
        conversation.setLastMessageAt(activityAt);
        conversationRepository.save(conversation);

        SupportChatMessageResponse response = SupportChatSupport.toMessageResponse(
                saved, adminUser.getFullName(), adminUser.getAvatarUrl(), attachments
        );
        webSocketPublisher.publish(SupportChatEvent.messageSent(targetUser.getId(), conversation.getId(), response));

        boolean hasUnread = notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                targetUser.getId(), NotificationType.SUPPORT_CHAT_MESSAGE,
                SupportChatSupport.SUPPORT_CONVERSATION_REF_TYPE, targetUser.getId()
        );
        if (!hasUnread) {
            String preview = !trimmed.isEmpty()
                    ? trimmed
                    : ChatAttachmentService.formatImagePreview(attachments.size());
            notificationService.notify(
                    targetUser.getId(), NotificationType.SUPPORT_CHAT_MESSAGE,
                    NotificationTemplates.supportChatFromAdminTitle(),
                    NotificationTemplates.supportChatMessageContent(adminUser.getFullName(), preview),
                    SupportChatSupport.SUPPORT_CONVERSATION_REF_TYPE, targetUser.getId()
            );
        }
        return response;
    }

    @Override
    @Transactional
    public MarkSupportChatReadResponse markUserMessagesRead(CurrentUser admin, Long userId) {
        AdminServiceSupport.requireAdmin(admin);
        loadUser(userId);
        Instant now = Instant.now(clock);
        SupportConversation conversation = conversationRepository.findByUserId(userId).orElse(null);
        if (conversation == null) {
            return new MarkSupportChatReadResponse(0, now);
        }
        int updatedCount = messageRepository.markUnreadAsReadBySenderRole(
                conversation.getId(), SupportChatSenderRole.USER, now
        );
        if (updatedCount > 0) {
            webSocketPublisher.publish(SupportChatEvent.messagesRead(
                    userId, conversation.getId(), SupportChatSenderRole.ADMIN, admin.id(), now, updatedCount
            ));
        }
        return new MarkSupportChatReadResponse(updatedCount, now);
    }

    private String resolveLastContent(SupportChatMessage lastMsg, Map<Long, Long> blankAttCounts) {
        if (lastMsg == null) {
            return null;
        }
        if (lastMsg.getContent() != null && !lastMsg.getContent().isBlank()) {
            return lastMsg.getContent();
        }
        long attCount = blankAttCounts.getOrDefault(lastMsg.getId(), 0L);
        return attCount > 0 ? ChatAttachmentService.formatImagePreview(attCount) : "";
    }

    private User loadUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
    }

    private String normalizeFilter(String filter) {
        if (filter == null || filter.isBlank()) {
            return "all";
        }
        String normalized = filter.trim().toLowerCase(Locale.ROOT);
        if (!"all".equals(normalized) && !"unread".equals(normalized)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR, "Giá trị filter không hợp lệ: " + filter,
                    Map.of("fields", Map.of("filter", "Chỉ chấp nhận all hoặc unread"))
            );
        }
        return normalized;
    }

    private Long parsePositiveLongOrNull(String value) {
        if (value == null || !value.matches("^\\d+$")) {
            return null;
        }
        try {
            long parsed = Long.parseLong(value);
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private boolean matchesKeyword(SupportConversation conv, User user, SupportChatMessage lastMsg, String kwLower) {
        if (String.valueOf(conv.getUserId()).equals(kwLower)) {
            return true;
        }
        if (user != null) {
            if (user.getFullName() != null && user.getFullName().toLowerCase(Locale.ROOT).contains(kwLower)) {
                return true;
            }
            if (user.getEmail() != null && user.getEmail().toLowerCase(Locale.ROOT).contains(kwLower)) {
                return true;
            }
            if (user.getPhoneNumber() != null && user.getPhoneNumber().toLowerCase(Locale.ROOT).contains(kwLower)) {
                return true;
            }
        }
        return lastMsg != null && lastMsg.getContent() != null
                && lastMsg.getContent().toLowerCase(Locale.ROOT).contains(kwLower);
    }
}
