package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.ChatAttachmentResponse;
import com.omnibid.dto.chat.MarkOrderChatReadResponse;
import com.omnibid.dto.chat.OrderChatMessageResponse;
import com.omnibid.dto.chat.OrderChatResponse;
import com.omnibid.dto.chat.SendOrderChatMessageRequest;
import com.omnibid.dto.websocket.OrderChatEvent;
import com.omnibid.entity.Order;
import com.omnibid.entity.OrderChatMessage;
import com.omnibid.entity.User;
import com.omnibid.enums.ChatAttachmentScope;
import com.omnibid.enums.NotificationType;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.OrderChatMessageRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.OrderAccessPolicy;
import com.omnibid.service.ChatAttachmentService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.OrderChatPolicy;
import com.omnibid.service.OrderChatService;
import com.omnibid.service.OrderChatWebSocketPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class OrderChatServiceImpl implements OrderChatService {

    private final OrderRepository orderRepository;
    private final OrderChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;
    private final OrderAccessPolicy orderAccessPolicy;
    private final NotificationService notificationService;
    private final OrderChatWebSocketPublisher chatWebSocketPublisher;
    private final ChatAttachmentService chatAttachmentService;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public OrderChatServiceImpl(
            OrderRepository orderRepository,
            OrderChatMessageRepository chatMessageRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository,
            OrderAccessPolicy orderAccessPolicy,
            NotificationService notificationService,
            OrderChatWebSocketPublisher chatWebSocketPublisher,
            ChatAttachmentService chatAttachmentService,
            AppProperties appProperties,
            Clock clock
    ) {
        this.orderRepository = orderRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
        this.orderAccessPolicy = orderAccessPolicy;
        this.notificationService = notificationService;
        this.chatWebSocketPublisher = chatWebSocketPublisher;
        this.chatAttachmentService = chatAttachmentService;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    public OrderChatServiceImpl(
            OrderRepository orderRepository,
            OrderChatMessageRepository chatMessageRepository,
            UserRepository userRepository,
            NotificationRepository notificationRepository,
            OrderAccessPolicy orderAccessPolicy,
            NotificationService notificationService,
            OrderChatWebSocketPublisher chatWebSocketPublisher,
            AppProperties appProperties,
            Clock clock
    ) {
        this(orderRepository, chatMessageRepository, userRepository, notificationRepository,
                orderAccessPolicy, notificationService, chatWebSocketPublisher, null, appProperties, clock);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderChatResponse getMessages(CurrentUser currentUser, Long orderId, Long beforeId, Integer size) {
        Order order = loadOrder(orderId);
        orderAccessPolicy.requireChatViewer(order, currentUser);

        int defaultSize = Math.max(1, appProperties.getChat().getDefaultPageSize());
        int maxSize = Math.max(defaultSize, appProperties.getChat().getMaxPageSize());
        int pageSize = (size == null || size <= 0) ? defaultSize : Math.min(size, maxSize);

        PageRequest fetchRequest = PageRequest.of(0, pageSize + 1);
        List<OrderChatMessage> fetched = beforeId != null
                ? chatMessageRepository.findBeforeIdByOrderId(orderId, beforeId, fetchRequest)
                : chatMessageRepository.findLatestByOrderId(orderId, fetchRequest);

        boolean hasMore = fetched.size() > pageSize;
        List<OrderChatMessage> slice = new ArrayList<>(hasMore ? fetched.subList(0, pageSize) : fetched);
        Collections.reverse(slice);
        Long nextBeforeId = (hasMore && !slice.isEmpty()) ? slice.get(0).getId() : null;

        long totalCount = chatMessageRepository.countByOrderId(orderId);
        long unreadCount = currentUser.isAdmin()
                ? 0L
                : chatMessageRepository.countByOrderIdAndSenderIdNotAndReadAtIsNull(orderId, currentUser.id());

        Map<Long, User> parties = loadParties(order);
        User buyer = parties.get(order.getBuyerId());
        User seller = parties.get(order.getSellerId());

        List<Long> messageIds = slice.stream().map(OrderChatMessage::getId).toList();
        Map<Long, List<ChatAttachmentResponse>> attachmentsByMsgId =
                (chatAttachmentService != null && !messageIds.isEmpty())
                        ? chatAttachmentService.loadByOrderMessageIds(messageIds)
                        : Collections.emptyMap();

        List<OrderChatMessageResponse> messages = slice.stream()
                .map(m -> toMessageResponse(m, order, parties, attachmentsByMsgId.getOrDefault(m.getId(), List.of())))
                .toList();

        boolean isOpen = OrderChatPolicy.isChatOpen(order.getStatus());
        return new OrderChatResponse(
                order.getId(),
                order.getStatus(),
                isOpen,
                OrderChatPolicy.closedReason(order.getStatus()),
                totalCount,
                unreadCount,
                hasMore,
                nextBeforeId,
                order.getBuyerId(),
                buyer != null ? safeName(buyer.getFullName()) : null,
                buyer != null ? buyer.getAvatarUrl() : null,
                order.getSellerId(),
                seller != null ? safeName(seller.getFullName()) : null,
                seller != null ? seller.getAvatarUrl() : null,
                messages
        );
    }

    @Override
    @Transactional
    public OrderChatMessageResponse sendMessage(
            CurrentUser currentUser,
            Long orderId,
            SendOrderChatMessageRequest request
    ) {
        Order order = loadOrder(orderId);
        orderAccessPolicy.requireChatParticipant(order, currentUser);

        if (!OrderChatPolicy.isChatOpen(order.getStatus())) {
            throw new BusinessException(ErrorCode.ORDER_CHAT_CLOSED);
        }

        List<Long> attachmentIds = request != null ? request.attachmentIds() : null;
        boolean hasAttachments = attachmentIds != null && !attachmentIds.isEmpty();
        String trimmed = request != null && request.content() != null ? request.content().trim() : "";
        int maxLength = Math.max(1, appProperties.getChat().getMaxMessageLength());
        if (trimmed.isEmpty() && !hasAttachments) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Nội dung tin nhắn không được để trống",
                    Map.of("fields", Map.of("content", "Cần nhập nội dung hoặc đính kèm ít nhất 1 ảnh"))
            );
        }
        if (trimmed.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Nội dung tin nhắn tối đa " + maxLength + " ký tự",
                    Map.of("fields", Map.of("content", "Nội dung tin nhắn tối đa " + maxLength + " ký tự"))
            );
        }

        OrderChatMessage saved = chatMessageRepository.saveAndFlush(OrderChatMessage.builder()
                .orderId(orderId)
                .senderId(currentUser.id())
                .content(trimmed)
                .build());

        List<ChatAttachmentResponse> attachments = (hasAttachments && chatAttachmentService != null)
                ? chatAttachmentService.claimAndAttach(
                        currentUser, ChatAttachmentScope.ORDER, orderId, attachmentIds, saved.getId()
                )
                : List.of();

        Map<Long, User> parties = loadParties(order);
        OrderChatMessageResponse response = toMessageResponse(saved, order, parties, attachments);

        chatWebSocketPublisher.publish(OrderChatEvent.messageSent(orderId, order.getStatus(), response));

        Long recipientId = currentUser.id().equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
        boolean hasUnreadChatNoti = notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                recipientId, NotificationType.ORDER_CHAT_MESSAGE, "ORDER", orderId
        );
        if (!hasUnreadChatNoti) {
            User sender = parties.get(currentUser.id());
            String senderName = sender != null ? safeName(sender.getFullName()) : "";
            String preview = !trimmed.isEmpty()
                    ? trimmed
                    : ChatAttachmentService.formatImagePreview(attachments.size());
            notificationService.notify(
                    recipientId,
                    NotificationType.ORDER_CHAT_MESSAGE,
                    NotificationTemplates.orderChatMessageTitle(orderId),
                    NotificationTemplates.orderChatMessageContent(orderId, senderName, preview),
                    "ORDER",
                    orderId
            );
        }

        return response;
    }

    @Override
    @Transactional
    public MarkOrderChatReadResponse markAsRead(CurrentUser currentUser, Long orderId) {
        Order order = loadOrder(orderId);
        orderAccessPolicy.requireChatParticipant(order, currentUser);

        Instant now = Instant.now(clock);
        int updatedCount = chatMessageRepository.markUnreadAsRead(orderId, currentUser.id(), now);

        if (updatedCount > 0) {
            chatWebSocketPublisher.publish(
                    OrderChatEvent.messagesRead(orderId, order.getStatus(), currentUser.id(), now, updatedCount)
            );
        }

        return new MarkOrderChatReadResponse(updatedCount, now);
    }

    private Order loadOrder(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn hàng"));
    }

    private Map<Long, User> loadParties(Order order) {
        return userRepository.findAllById(Set.of(order.getBuyerId(), order.getSellerId())).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    private OrderChatMessageResponse toMessageResponse(
            OrderChatMessage message,
            Order order,
            Map<Long, User> parties,
            List<ChatAttachmentResponse> attachments
    ) {
        String senderRole = message.getSenderId().equals(order.getBuyerId()) ? "BUYER" : "SELLER";
        User sender = parties.get(message.getSenderId());
        return new OrderChatMessageResponse(
                message.getId(),
                message.getOrderId(),
                message.getSenderId(),
                sender != null ? safeName(sender.getFullName()) : null,
                sender != null ? sender.getAvatarUrl() : null,
                senderRole,
                message.getContent(),
                attachments != null ? attachments : List.of(),
                message.getCreatedAt(),
                message.getReadAt()
        );
    }

    private String safeName(String name) {
        return name != null ? name : "";
    }
}
