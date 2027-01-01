package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.MarkOrderChatReadResponse;
import com.omnibid.dto.chat.OrderChatMessageResponse;
import com.omnibid.dto.chat.OrderChatResponse;
import com.omnibid.dto.chat.SendOrderChatMessageRequest;
import com.omnibid.dto.websocket.OrderChatEvent;
import com.omnibid.entity.Order;
import com.omnibid.entity.OrderChatMessage;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.repository.NotificationRepository;
import com.omnibid.repository.OrderChatMessageRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.OrderAccessPolicy;
import com.omnibid.service.NotificationService;
import com.omnibid.service.OrderChatPolicy;
import com.omnibid.service.OrderChatService;
import com.omnibid.service.OrderChatWebSocketPublisher;
import lombok.RequiredArgsConstructor;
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
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderChatServiceImpl implements OrderChatService {

    private final OrderRepository orderRepository;
    private final OrderChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;
    private final OrderAccessPolicy orderAccessPolicy;
    private final NotificationService notificationService;
    private final OrderChatWebSocketPublisher chatWebSocketPublisher;
    private final AppProperties appProperties;
    private final Clock clock;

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

        Map<Long, String> partyNames = loadPartyNames(order);
        String buyerName = partyNames.get(order.getBuyerId());
        String sellerName = partyNames.get(order.getSellerId());

        List<OrderChatMessageResponse> messages = slice.stream()
                .map(m -> toMessageResponse(m, order, partyNames))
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
                buyerName,
                order.getSellerId(),
                sellerName,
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

        String trimmed = request != null && request.content() != null ? request.content().trim() : "";
        int maxLength = Math.max(1, appProperties.getChat().getMaxMessageLength());
        if (trimmed.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Nội dung tin nhắn không được để trống",
                    Map.of("fields", Map.of("content", "Nội dung tin nhắn không được để trống"))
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

        Map<Long, String> partyNames = loadPartyNames(order);
        OrderChatMessageResponse response = toMessageResponse(saved, order, partyNames);

        chatWebSocketPublisher.publish(OrderChatEvent.messageSent(orderId, order.getStatus(), response));

        Long recipientId = currentUser.id().equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
        boolean hasUnreadChatNoti = notificationRepository.existsByUserIdAndTypeAndRefTypeAndRefIdAndIsReadFalse(
                recipientId, NotificationType.ORDER_CHAT_MESSAGE, "ORDER", orderId
        );
        if (!hasUnreadChatNoti) {
            String senderName = partyNames.get(currentUser.id());
            notificationService.notify(
                    recipientId,
                    NotificationType.ORDER_CHAT_MESSAGE,
                    NotificationTemplates.orderChatMessageTitle(orderId),
                    NotificationTemplates.orderChatMessageContent(orderId, senderName, trimmed),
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

    private Map<Long, String> loadPartyNames(Order order) {
        return userRepository.findAllById(Set.of(order.getBuyerId(), order.getSellerId())).stream()
                .collect(Collectors.toMap(User::getId, u -> u.getFullName() != null ? u.getFullName() : "", (a, b) -> a));
    }

    private OrderChatMessageResponse toMessageResponse(
            OrderChatMessage message,
            Order order,
            Map<Long, String> partyNames
    ) {
        String senderRole = message.getSenderId().equals(order.getBuyerId()) ? "BUYER" : "SELLER";
        return new OrderChatMessageResponse(
                message.getId(),
                message.getOrderId(),
                message.getSenderId(),
                partyNames.get(message.getSenderId()),
                senderRole,
                message.getContent(),
                message.getCreatedAt(),
                message.getReadAt()
        );
    }
}
