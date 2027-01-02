package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ChatImageValidator;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.ChatAttachmentResponse;
import com.omnibid.dto.storage.StoredImage;
import com.omnibid.entity.ChatAttachment;
import com.omnibid.entity.Order;
import com.omnibid.enums.ChatAttachmentScope;
import com.omnibid.repository.ChatAttachmentRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.OrderAccessPolicy;
import com.omnibid.service.ChatAttachmentService;
import com.omnibid.service.ImageStorageService;
import com.omnibid.service.OrderChatPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatAttachmentServiceImpl implements ChatAttachmentService {

    private final ChatAttachmentRepository chatAttachmentRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final OrderAccessPolicy orderAccessPolicy;
    private final ChatImageValidator chatImageValidator;
    private final ImageStorageService imageStorageService;
    private final TransactionTemplate transactionTemplate;
    private final AppProperties appProperties;

    @Value("${cloudinary.folder:omnibid}")
    private String cloudinaryFolder = "omnibid";

    @Override
    public ChatAttachmentResponse uploadImage(
            CurrentUser caller,
            ChatAttachmentScope scope,
            Long targetId,
            MultipartFile file
    ) {
        if (scope == null || targetId == null || targetId <= 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Thiếu thông tin scope hoặc targetId hợp lệ",
                    Map.of("fields", Map.of("targetId", "scope và targetId là bắt buộc"))
            );
        }

        authorizeUpload(caller, scope, targetId);

        long maxSizeBytes = appProperties.getChat().getImage().getMaxSizeBytes();
        ChatImageValidator.ValidatedChatImage validated = chatImageValidator.validate(file, maxSizeBytes);

        String baseFolder = (cloudinaryFolder != null && !cloudinaryFolder.isBlank())
                ? cloudinaryFolder.trim()
                : "omnibid";
        String folder = baseFolder + "/chat/" + scope.name().toLowerCase(Locale.ROOT);
        String randomPublicId = UUID.randomUUID().toString();

        StoredImage uploaded = imageStorageService.upload(validated.bytes(), folder, randomPublicId);

        try {
            ChatAttachment saved = transactionTemplate.execute(status -> chatAttachmentRepository.saveAndFlush(
                    ChatAttachment.builder()
                            .scope(scope)
                            .targetId(targetId)
                            .uploaderId(caller.id())
                            .publicId(uploaded.publicId())
                            .url(uploaded.url())
                            .originalFilename(validated.sanitizedFilename())
                            .contentType(validated.contentType())
                            .fileSizeBytes(validated.fileSizeBytes())
                            .width(uploaded.width())
                            .height(uploaded.height())
                            .build()
            ));
            return ChatAttachmentResponse.from(saved);
        } catch (RuntimeException ex) {
            imageStorageService.delete(uploaded.publicId());
            throw ex;
        }
    }

    @Override
    @Transactional
    public List<ChatAttachmentResponse> claimAndAttach(
            CurrentUser caller,
            ChatAttachmentScope scope,
            Long targetId,
            List<Long> attachmentIds,
            Long messageId
    ) {
        if (attachmentIds == null || attachmentIds.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<Long> uniqueIds = new LinkedHashSet<>();
        for (Long id : attachmentIds) {
            if (id == null || id <= 0) {
                throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_INVALID_STATE);
            }
            uniqueIds.add(id);
        }

        int maxPerMessage = Math.max(1, appProperties.getChat().getImage().getMaxPerMessage());
        if (uniqueIds.size() > maxPerMessage) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Mỗi tin nhắn chỉ được đính kèm tối đa " + maxPerMessage + " ảnh",
                    Map.of("fields", Map.of("attachmentIds", "Tối đa " + maxPerMessage + " ảnh mỗi tin nhắn"))
            );
        }

        List<ChatAttachment> found = chatAttachmentRepository.findByIdIn(uniqueIds);
        if (found.size() != uniqueIds.size()) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_INVALID_STATE);
        }

        Map<Long, ChatAttachment> byId = found.stream()
                .collect(Collectors.toMap(ChatAttachment::getId, Function.identity(), (a, b) -> a));

        List<ChatAttachment> ordered = new ArrayList<>(uniqueIds.size());
        for (Long id : uniqueIds) {
            ChatAttachment att = byId.get(id);
            if (att == null
                    || !caller.id().equals(att.getUploaderId())
                    || att.getScope() != scope
                    || !targetId.equals(att.getTargetId())
                    || att.getOrderChatMessageId() != null
                    || att.getSupportChatMessageId() != null) {
                throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_INVALID_STATE);
            }
            if (scope == ChatAttachmentScope.ORDER) {
                att.setOrderChatMessageId(messageId);
            } else {
                att.setSupportChatMessageId(messageId);
            }
            ordered.add(att);
        }

        chatAttachmentRepository.saveAll(ordered);
        return ordered.stream().map(ChatAttachmentResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<ChatAttachmentResponse>> loadByOrderMessageIds(Collection<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return chatAttachmentRepository.findByOrderChatMessageIdInOrderByIdAsc(messageIds).stream()
                .collect(Collectors.groupingBy(
                        ChatAttachment::getOrderChatMessageId,
                        Collectors.mapping(ChatAttachmentResponse::from, Collectors.toList())
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<ChatAttachmentResponse>> loadBySupportMessageIds(Collection<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return chatAttachmentRepository.findBySupportChatMessageIdInOrderByIdAsc(messageIds).stream()
                .collect(Collectors.groupingBy(
                        ChatAttachment::getSupportChatMessageId,
                        Collectors.mapping(ChatAttachmentResponse::from, Collectors.toList())
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Long> countByOrderMessageIds(Collection<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return toCountMap(chatAttachmentRepository.countByOrderChatMessageIdIn(messageIds));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Long> countBySupportMessageIds(Collection<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return toCountMap(chatAttachmentRepository.countBySupportChatMessageIdIn(messageIds));
    }

    private void authorizeUpload(CurrentUser caller, ChatAttachmentScope scope, Long targetId) {
        if (scope == ChatAttachmentScope.ORDER) {
            Order order = orderRepository.findById(targetId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn hàng"));
            orderAccessPolicy.requireChatParticipant(order, caller);
            if (!OrderChatPolicy.isChatOpen(order.getStatus())) {
                throw new BusinessException(ErrorCode.ORDER_CHAT_CLOSED);
            }
            return;
        }

        if (!caller.isAdmin()) {
            if (!caller.id().equals(targetId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Không có quyền tải ảnh vào luồng hỗ trợ của người khác");
            }
            return;
        }

        if (caller.id().equals(targetId)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Quản trị viên không thể tự gửi ảnh hỗ trợ cho chính mình",
                    Map.of("fields", Map.of("targetId", "Không thể tự gửi ảnh cho chính mình"))
            );
        }
        if (!userRepository.existsById(targetId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng");
        }
    }

    private Map<Long, Long> toCountMap(List<Object[]> rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> map = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] instanceof Number id && row[1] instanceof Number cnt) {
                map.put(id.longValue(), cnt.longValue());
            }
        }
        return map;
    }
}
