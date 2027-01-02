package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.ChatAttachmentResponse;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.entity.SupportChatMessage;
import com.omnibid.entity.SupportConversation;
import com.omnibid.entity.User;
import com.omnibid.enums.SupportChatSenderRole;
import com.omnibid.repository.SupportChatMessageRepository;
import com.omnibid.repository.SupportConversationRepository;
import com.omnibid.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class SupportChatSupport {

    public static final String SUPPORT_CONVERSATION_REF_TYPE = "SUPPORT_CONVERSATION";

    private SupportChatSupport() {}

    public static String validateAndTrimContent(String rawContent, boolean hasAttachments, int maxLength) {
        String trimmed = rawContent != null ? rawContent.trim() : "";
        int limit = Math.max(1, maxLength);
        if (trimmed.isEmpty() && !hasAttachments) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Nội dung tin nhắn không được để trống",
                    Map.of("fields", Map.of("content", "Cần nhập nội dung hoặc đính kèm ít nhất 1 ảnh"))
            );
        }
        if (trimmed.length() > limit) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Nội dung tin nhắn tối đa " + limit + " ký tự",
                    Map.of("fields", Map.of("content", "Nội dung tin nhắn tối đa " + limit + " ký tự"))
            );
        }
        return trimmed;
    }

    public static SupportConversation getOrCreateConversation(
            SupportConversationRepository conversationRepository,
            Long userId
    ) {
        return conversationRepository.findByUserId(userId)
                .orElseGet(() -> {
                    try {
                        return conversationRepository.saveAndFlush(
                                SupportConversation.builder().userId(userId).build()
                        );
                    } catch (DataIntegrityViolationException ex) {
                        return conversationRepository.findByUserId(userId).orElseThrow(() -> ex);
                    }
                });
    }

    public static SupportChatThreadResponse buildThread(
            User targetUser,
            SupportConversation conversation,
            SupportChatSenderRole unreadCounterRole,
            Long beforeId,
            Integer size,
            SupportChatMessageRepository messageRepository,
            UserRepository userRepository,
            ChatAttachmentService chatAttachmentService,
            AppProperties appProperties
    ) {
        if (conversation == null) {
            return new SupportChatThreadResponse(
                    targetUser.getId(),
                    safeName(targetUser.getFullName()),
                    targetUser.getAvatarUrl(),
                    targetUser.getStatus(),
                    null,
                    0L,
                    0L,
                    false,
                    null,
                    List.of()
            );
        }

        int defaultSize = Math.max(1, appProperties.getChat().getDefaultPageSize());
        int maxSize = Math.max(defaultSize, appProperties.getChat().getMaxPageSize());
        int pageSize = (size == null || size <= 0) ? defaultSize : Math.min(size, maxSize);

        PageRequest fetchRequest = PageRequest.of(0, pageSize + 1);
        List<SupportChatMessage> fetched = beforeId != null
                ? messageRepository.findBeforeIdByConversationId(conversation.getId(), beforeId, fetchRequest)
                : messageRepository.findLatestByConversationId(conversation.getId(), fetchRequest);

        boolean hasMore = fetched.size() > pageSize;
        List<SupportChatMessage> slice = new ArrayList<>(hasMore ? fetched.subList(0, pageSize) : fetched);
        Collections.reverse(slice);
        Long nextBeforeId = (hasMore && !slice.isEmpty()) ? slice.get(0).getId() : null;

        long totalCount = messageRepository.countByConversationId(conversation.getId());
        long unreadCount = messageRepository.countByConversationIdAndSenderRoleAndReadAtIsNull(
                conversation.getId(), unreadCounterRole
        );

        Map<Long, User> senders = loadSenders(slice, targetUser, userRepository);
        List<Long> messageIds = slice.stream().map(SupportChatMessage::getId).toList();
        Map<Long, List<ChatAttachmentResponse>> attachmentsByMsgId =
                (chatAttachmentService != null && !messageIds.isEmpty())
                        ? chatAttachmentService.loadBySupportMessageIds(messageIds)
                        : Collections.emptyMap();

        List<SupportChatMessageResponse> messages = slice.stream()
                .map(m -> {
                    User sender = senders.get(m.getSenderId());
                    return toMessageResponse(
                            m,
                            sender != null ? sender.getFullName() : "",
                            sender != null ? sender.getAvatarUrl() : null,
                            attachmentsByMsgId.getOrDefault(m.getId(), List.of())
                    );
                })
                .toList();

        return new SupportChatThreadResponse(
                targetUser.getId(),
                safeName(targetUser.getFullName()),
                targetUser.getAvatarUrl(),
                targetUser.getStatus(),
                conversation.getId(),
                totalCount,
                unreadCount,
                hasMore,
                nextBeforeId,
                messages
        );
    }

    public static SupportChatMessageResponse toMessageResponse(
            SupportChatMessage message,
            String senderName,
            String senderAvatarUrl,
            List<ChatAttachmentResponse> attachments
    ) {
        return new SupportChatMessageResponse(
                message.getId(),
                message.getConversationId(),
                message.getSenderId(),
                safeName(senderName),
                senderAvatarUrl,
                message.getSenderRole(),
                message.getContent(),
                attachments != null ? attachments : List.of(),
                message.getCreatedAt(),
                message.getReadAt()
        );
    }

    public static Map<Long, Long> toUnreadCountMap(List<Object[]> rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> result = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] instanceof Number convId && row[1] instanceof Number cnt) {
                result.put(convId.longValue(), cnt.longValue());
            }
        }
        return result;
    }

    public static String safeName(String name) {
        return name != null ? name : "";
    }

    private static Map<Long, User> loadSenders(
            List<SupportChatMessage> messages,
            User targetUser,
            UserRepository userRepository
    ) {
        Map<Long, User> users = new HashMap<>();
        users.put(targetUser.getId(), targetUser);
        Set<Long> missingIds = messages.stream()
                .map(SupportChatMessage::getSenderId)
                .filter(id -> !users.containsKey(id))
                .collect(Collectors.toSet());
        if (!missingIds.isEmpty()) {
            userRepository.findAllById(missingIds)
                    .forEach(u -> users.put(u.getId(), u));
        }
        return users;
    }
}
