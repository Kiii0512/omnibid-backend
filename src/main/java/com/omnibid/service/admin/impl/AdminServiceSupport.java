package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.MaskingUtils;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.common.SearchKeywordUtils;
import com.omnibid.dto.user.UserRef;
import com.omnibid.dto.user.UserSummary;
import com.omnibid.dto.websocket.AuctionEvent;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.ProductImage;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionEventType;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.NotificationType;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.WebSocketPublisher;

import java.time.Instant;
import java.util.List;

final class AdminServiceSupport {

    static final List<AuctionStatus> OPEN_AUCTION_STATUSES =
            List.of(AuctionStatus.SCHEDULED, AuctionStatus.ACTIVE);

    private AdminServiceSupport() {
    }

    static void requireAdmin(CurrentUser admin) {
        if (admin == null || !admin.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Yêu cầu quyền quản trị viên");
        }
    }

    static String normalizeKeyword(String keyword) {
        return SearchKeywordUtils.escapeLike(keyword);
    }

    static String resolvePrimaryImageUrl(List<ProductImage> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        return images.stream()
                .filter(img -> Boolean.TRUE.equals(img.getIsPrimary()))
                .findFirst()
                .orElse(images.get(0))
                .getImageUrl();
    }

    static UserRef toUserRef(User user, Long fallbackId) {
        if (user == null) {
            return new UserRef(fallbackId, null);
        }
        return new UserRef(user.getId(), user.getFullName());
    }

    static UserSummary toUserSummary(User user) {
        if (user == null) {
            return null;
        }
        return new UserSummary(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                user.getStatus(),
                user.getAvatarUrl(),
                user.isEmailVerified(),
                user.hasPassword()
        );
    }

    static void notifyAuctionCancelled(NotificationService notificationService, Auction auction, String reason) {
        String title = NotificationTemplates.auctionCancelledTitle(reason);
        String content = NotificationTemplates.auctionCancelledContent(auction.getId(), reason);
        notificationService.notify(auction.getSellerId(), NotificationType.AUCTION_CANCELLED, title, content, "AUCTION", auction.getId());
        if (auction.getHighestBidderId() != null) {
            notificationService.notify(auction.getHighestBidderId(), NotificationType.AUCTION_CANCELLED, title, content, "AUCTION", auction.getId());
        }
    }

    static void notifyOrderCancelledBoth(NotificationService notificationService, Order order, String reason) {
        String title = NotificationTemplates.orderCancelledTitle(order.getId(), reason);
        String content = NotificationTemplates.orderCancelledContent(order.getId(), reason);
        notificationService.notify(order.getBuyerId(), NotificationType.ORDER_UPDATE, title, content, "ORDER", order.getId());
        notificationService.notify(order.getSellerId(), NotificationType.ORDER_UPDATE, title, content, "ORDER", order.getId());
    }

    static void broadcastAuctionCancelled(
            UserRepository userRepository,
            WebSocketPublisher webSocketPublisher,
            Auction auction,
            Instant now
    ) {
        String maskedLeaderName = auction.getHighestBidderId() != null
                ? userRepository.findById(auction.getHighestBidderId())
                        .map(User::getFullName)
                        .map(MaskingUtils::maskName)
                        .orElse(null)
                : null;
        webSocketPublisher.publishAuctionEvent(
                AuctionEvent.of(AuctionEventType.AUCTION_CANCELLED, auction, maskedLeaderName, null, now)
        );
    }
}
