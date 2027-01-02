package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.chat.ChatConversationItemResponse;
import com.omnibid.dto.chat.ChatConversationsResponse;
import com.omnibid.entity.Order;
import com.omnibid.entity.OrderChatMessage;
import com.omnibid.entity.Product;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.repository.OrderChatMessageRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.service.ChatAttachmentService;
import com.omnibid.service.ChatConversationService;
import com.omnibid.service.OrderChatPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ChatConversationServiceImpl implements ChatConversationService {

    private static final int DEFAULT_CONVERSATION_SIZE = 30;
    private static final int MAX_PREVIEW_LENGTH = 160;

    private final OrderRepository orderRepository;
    private final OrderChatMessageRepository chatMessageRepository;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final UserRepository userRepository;
    private final ChatAttachmentService chatAttachmentService;
    private final AppProperties appProperties;

    @Autowired
    public ChatConversationServiceImpl(
            OrderRepository orderRepository,
            OrderChatMessageRepository chatMessageRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            UserRepository userRepository,
            ChatAttachmentService chatAttachmentService,
            AppProperties appProperties
    ) {
        this.orderRepository = orderRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.userRepository = userRepository;
        this.chatAttachmentService = chatAttachmentService;
        this.appProperties = appProperties;
    }

    public ChatConversationServiceImpl(
            OrderRepository orderRepository,
            OrderChatMessageRepository chatMessageRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            UserRepository userRepository,
            AppProperties appProperties
    ) {
        this(orderRepository, chatMessageRepository, productRepository,
                productImageRepository, userRepository, null, appProperties);
    }

    @Override
    @Transactional(readOnly = true)
    public ChatConversationsResponse getMyConversations(Long userId, String filter, Integer size) {
        String normalizedFilter = normalizeAndValidateFilter(filter);
        int maxConversations = Math.max(1, appProperties.getChat().getMaxConversations());
        int effectiveSize = (size == null || size <= 0)
                ? Math.min(DEFAULT_CONVERSATION_SIZE, maxConversations)
                : Math.min(size, maxConversations);

        List<Order> eligibleOrders = orderRepository.findChatEligibleOrdersByUserId(
                userId, OrderChatPolicy.openStatuses()
        );
        if (eligibleOrders.isEmpty()) {
            return new ChatConversationsResponse(0L, 0L, List.of());
        }

        List<Order> ownedOrders = eligibleOrders.stream()
                .filter(o -> userId.equals(o.getBuyerId()) || userId.equals(o.getSellerId()))
                .toList();
        if (ownedOrders.isEmpty()) {
            return new ChatConversationsResponse(0L, 0L, List.of());
        }

        List<Long> orderIds = ownedOrders.stream().map(Order::getId).toList();
        Map<Long, OrderChatMessage> lastMessageByOrder = loadLatestMessages(orderIds);
        Map<Long, Long> unreadByOrder = loadUnreadCounts(orderIds, userId);

        List<ConversationCandidate> visible = new ArrayList<>(ownedOrders.size());
        long totalUnreadMessages = 0L;
        long totalUnreadConversations = 0L;

        for (Order order : ownedOrders) {
            boolean isOpen = OrderChatPolicy.isChatOpen(order.getStatus());
            OrderChatMessage lastMsg = lastMessageByOrder.get(order.getId());
            if (!isOpen && lastMsg == null) {
                continue;
            }
            long unreadCount = unreadByOrder.getOrDefault(order.getId(), 0L);
            if (unreadCount > 0) {
                totalUnreadMessages += unreadCount;
                totalUnreadConversations++;
            }
            Instant activityAt = (lastMsg != null && lastMsg.getCreatedAt() != null)
                    ? lastMsg.getCreatedAt()
                    : order.getCreatedAt();
            visible.add(new ConversationCandidate(order, isOpen, lastMsg, unreadCount, activityAt));
        }

        Comparator<ConversationCandidate> comparator = Comparator
                .comparing(ConversationCandidate::activityAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(c -> c.order().getId(), Comparator.reverseOrder());

        List<ConversationCandidate> filtered = visible.stream()
                .filter(c -> matchesFilter(c, normalizedFilter))
                .sorted(comparator)
                .limit(effectiveSize)
                .toList();

        if (filtered.isEmpty()) {
            return new ChatConversationsResponse(totalUnreadMessages, totalUnreadConversations, List.of());
        }

        Set<Long> productIds = filtered.stream()
                .map(c -> c.order().getProductId())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> counterpartyIds = new HashSet<>();
        List<Long> blankLastMsgIds = new ArrayList<>();
        for (ConversationCandidate c : filtered) {
            Long cpId = resolveCounterpartyId(c.order(), userId);
            if (cpId != null) {
                counterpartyIds.add(cpId);
            }
            if (c.lastMessage() != null && (c.lastMessage().getContent() == null || c.lastMessage().getContent().isBlank())) {
                blankLastMsgIds.add(c.lastMessage().getId());
            }
        }

        Map<Long, Product> products = productIds.isEmpty()
                ? Collections.emptyMap()
                : productRepository.findAllById(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Function.identity(), (a, b) -> a));
        Map<Long, String> thumbnails = loadThumbnails(productIds);
        Map<Long, User> users = counterpartyIds.isEmpty()
                ? Collections.emptyMap()
                : userRepository.findAllById(counterpartyIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        Map<Long, Long> blankAttachmentCounts = (chatAttachmentService != null && !blankLastMsgIds.isEmpty())
                ? chatAttachmentService.countByOrderMessageIds(blankLastMsgIds)
                : Collections.emptyMap();

        List<ChatConversationItemResponse> items = filtered.stream()
                .map(c -> toItemResponse(c, userId, products, thumbnails, users, blankAttachmentCounts))
                .toList();

        return new ChatConversationsResponse(totalUnreadMessages, totalUnreadConversations, items);
    }

    private String normalizeAndValidateFilter(String rawFilter) {
        if (rawFilter == null || rawFilter.isBlank()) {
            return "all";
        }
        String normalized = rawFilter.trim().toLowerCase(Locale.ROOT);
        if (!"all".equals(normalized) && !"open".equals(normalized) && !"unread".equals(normalized)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Tham số filter không hợp lệ",
                    Map.of("fields", Map.of("filter", "Chỉ chấp nhận các giá trị: all, open, unread"))
            );
        }
        return normalized;
    }

    private boolean matchesFilter(ConversationCandidate candidate, String filter) {
        return switch (filter) {
            case "open" -> candidate.isOpen();
            case "unread" -> candidate.unreadCount() > 0;
            default -> true;
        };
    }

    private Map<Long, OrderChatMessage> loadLatestMessages(List<Long> orderIds) {
        List<Object[]> rows = chatMessageRepository.findLatestMessageIdsByOrderIds(orderIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> messageIds = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            if (row[1] != null) {
                messageIds.add(((Number) row[1]).longValue());
            }
        }
        if (messageIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return chatMessageRepository.findAllById(messageIds).stream()
                .collect(Collectors.toMap(OrderChatMessage::getOrderId, Function.identity(), (a, b) -> a));
    }

    private Map<Long, Long> loadUnreadCounts(List<Long> orderIds, Long userId) {
        List<Object[]> rows = chatMessageRepository.countUnreadByOrderIds(orderIds, userId);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> map = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            if (row[0] != null && row[1] != null) {
                map.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }
        return map;
    }

    private Map<Long, String> loadThumbnails(Set<Long> productIds) {
        if (productIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<ProductImage>> grouped = productImageRepository
                .findByProductIdInOrderByIdAsc(productIds).stream()
                .collect(Collectors.groupingBy(ProductImage::getProductId));
        Map<Long, String> result = new HashMap<>(grouped.size());
        grouped.forEach((pid, imgs) -> {
            if (imgs != null && !imgs.isEmpty()) {
                String url = imgs.stream()
                        .filter(img -> Boolean.TRUE.equals(img.getIsPrimary()))
                        .map(ProductImage::getImageUrl)
                        .findFirst()
                        .orElse(imgs.get(0).getImageUrl());
                result.put(pid, url);
            }
        });
        return result;
    }

    private Long resolveCounterpartyId(Order order, Long callerId) {
        return callerId.equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
    }

    private ChatConversationItemResponse toItemResponse(
            ConversationCandidate c,
            Long callerId,
            Map<Long, Product> products,
            Map<Long, String> thumbnails,
            Map<Long, User> users,
            Map<Long, Long> blankAttachmentCounts
    ) {
        Order order = c.order();
        OrderChatMessage lastMsg = c.lastMessage();
        Product product = products.get(order.getProductId());
        boolean callerIsBuyer = callerId.equals(order.getBuyerId());
        Long counterpartyId = callerIsBuyer ? order.getSellerId() : order.getBuyerId();
        String counterpartyRole = callerIsBuyer ? "SELLER" : "BUYER";
        User counterparty = users.get(counterpartyId);

        String lastPreview = null;
        if (lastMsg != null) {
            if (lastMsg.getContent() != null && !lastMsg.getContent().isBlank()) {
                lastPreview = truncatePreview(lastMsg.getContent());
            } else {
                long attCount = blankAttachmentCounts.getOrDefault(lastMsg.getId(), 0L);
                lastPreview = attCount > 0 ? ChatAttachmentService.formatImagePreview(attCount) : "";
            }
        }

        return new ChatConversationItemResponse(
                order.getId(),
                order.getStatus(),
                c.isOpen(),
                OrderChatPolicy.closedReason(order.getStatus()),
                product != null ? product.getTitle() : null,
                thumbnails.get(order.getProductId()),
                counterpartyId,
                counterparty != null ? (counterparty.getFullName() != null ? counterparty.getFullName() : "") : null,
                counterparty != null ? counterparty.getAvatarUrl() : null,
                counterpartyRole,
                lastMsg != null ? lastMsg.getId() : null,
                lastPreview,
                lastMsg != null ? lastMsg.getSenderId() : null,
                lastMsg != null ? lastMsg.getCreatedAt() : null,
                c.unreadCount(),
                order.getCreatedAt()
        );
    }

    private String truncatePreview(String content) {
        if (content == null || content.length() <= MAX_PREVIEW_LENGTH) {
            return content;
        }
        return content.substring(0, MAX_PREVIEW_LENGTH) + "...";
    }

    private record ConversationCandidate(
            Order order,
            boolean isOpen,
            OrderChatMessage lastMessage,
            long unreadCount,
            Instant activityAt
    ) {}
}
