package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.admin.AdminBanUserResponse;
import com.omnibid.dto.admin.AdminUnbanUserResponse;
import com.omnibid.dto.admin.AdminUserResponse;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductStatus;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.RefreshTokenService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.WebSocketPublisher;
import com.omnibid.service.admin.AdminUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserServiceImpl implements AdminUserService {

    private static final Set<String> USER_SORT_FIELDS = Set.of("createdAt", "id", "fullName", "email");

    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final NotificationService notificationService;
    private final WebSocketPublisher webSocketPublisher;
    private final RefreshTokenService refreshTokenService;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminUserResponse> getUsers(CurrentUser admin, String keyword, UserStatus status, UserRole role, Pageable pageable) {
        AdminServiceSupport.requireAdmin(admin);
        SortWhitelist.validate(pageable, USER_SORT_FIELDS);

        Page<User> page = userRepository.findAdminUsers(AdminServiceSupport.normalizeKeyword(keyword), status, role, pageable);
        return PageResponse.from(page, u -> new AdminUserResponse(
                u.getId(),
                u.getFullName(),
                u.getEmail(),
                u.getRole(),
                u.getStatus(),
                u.getAvatarUrl(),
                u.getPhoneNumber(),
                u.getCreatedAt()
        ));
    }

    @Override
    @Transactional
    public AdminBanUserResponse banUser(CurrentUser admin, Long userId, String reason) {
        AdminServiceSupport.requireAdmin(admin);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        if (user.getRole() == UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.CANNOT_BAN_ADMIN, "Không thể khóa tài khoản quản trị viên");
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.INVALID_STATUS_TRANSITION, "Tài khoản đã bị khóa");
        }

        // Single UPDATE without pessimistic lock on users (BUSINESS_RULES §5.9)
        userRepository.updateStatus(userId, UserStatus.BANNED);
        userRepository.incrementTokenVersion(userId);
        refreshTokenService.revokeAllForUser(userId);

        Instant now = Instant.now(clock);
        String auctionCancelReason = "Tài khoản người bán bị khóa";

        // Round 1: Lock open auctions where user is seller (id asc)
        List<Long> sellerAuctionIds = auctionRepository.findIdsBySellerIdAndStatusInOrderByIdAsc(
                userId, AdminServiceSupport.OPEN_AUCTION_STATUSES);
        List<Auction> cancelledAuctions = new ArrayList<>();
        SortedSet<Long> productIdsToRelease = new TreeSet<>();

        if (!sellerAuctionIds.isEmpty()) {
            for (Auction auc : auctionRepository.findAllByIdInForUpdateOrderByIdAsc(sellerAuctionIds)) {
                if (auc.isOpen()) {
                    auc.cancel(auctionCancelReason);
                    auc.setClosedAt(now);
                    auctionRepository.save(auc);
                    cancelledAuctions.add(auc);
                    productIdsToRelease.add(auc.getProductId());
                }
            }
        }

        // Round 2: Lock PENDING_PAYMENT orders where user is buyer or seller (id asc)
        List<Long> unpaidOrderIds = orderRepository.findUnpaidOrderIdsByUserOrderByIdAsc(userId);
        List<CancelledOrderNotice> cancelledOrders = new ArrayList<>();

        if (!unpaidOrderIds.isEmpty()) {
            for (Order o : orderRepository.findAllByIdInForUpdateOrderByIdAsc(unpaidOrderIds)) {
                if (o.getStatus() == OrderStatus.PENDING_PAYMENT) {
                    boolean userIsBuyer = o.getBuyerId().equals(userId);
                    String orderCancelReason = userIsBuyer ? "Tài khoản người mua bị khóa" : "Tài khoản người bán bị khóa";
                    o.cancel(orderCancelReason, now);
                    orderRepository.save(o);
                    Long otherPartyId = userIsBuyer ? o.getSellerId() : o.getBuyerId();
                    cancelledOrders.add(new CancelledOrderNotice(o.getId(), otherPartyId, orderCancelReason));
                    if (o.getProductId() != null) {
                        productIdsToRelease.add(o.getProductId());
                    }
                }
            }
        }

        // Round 3: Lock related products (id asc) and release (except HIDDEN)
        if (!productIdsToRelease.isEmpty()) {
            for (Product prod : productRepository.findAllByIdInForUpdateOrderByIdAsc(new ArrayList<>(productIdsToRelease))) {
                if (prod.getStatus() == ProductStatus.IN_AUCTION || prod.getStatus() == ProductStatus.RESERVED) {
                    prod.release();
                    productRepository.save(prod);
                }
            }
        }

        // Notifications & WebSocket (all emitted AFTER_COMMIT)
        for (Auction auc : cancelledAuctions) {
            AdminServiceSupport.notifyAuctionCancelled(notificationService, auc, auctionCancelReason);
            AdminServiceSupport.broadcastAuctionCancelled(userRepository, webSocketPublisher, auc, now);
        }
        for (CancelledOrderNotice notice : cancelledOrders) {
            notificationService.notify(
                    notice.recipientId(),
                    NotificationType.ORDER_UPDATE,
                    NotificationTemplates.orderCancelledTitle(notice.orderId(), notice.reason()),
                    NotificationTemplates.orderCancelledContent(notice.orderId(), notice.reason()),
                    "ORDER",
                    notice.orderId()
            );
        }

        log.info("Admin {} action=USER_BAN target=USER:{} reason={} cancelledAuctions={} cancelledOrders={}",
                admin.id(), userId, reason, cancelledAuctions.size(), cancelledOrders.size());

        return new AdminBanUserResponse(userId, UserStatus.BANNED, cancelledAuctions.size(), cancelledOrders.size());
    }

    @Override
    @Transactional
    public AdminUnbanUserResponse unbanUser(CurrentUser admin, Long userId, String reason) {
        AdminServiceSupport.requireAdmin(admin);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        if (user.getStatus() != UserStatus.BANNED) {
            throw new BusinessException(ErrorCode.INVALID_STATUS_TRANSITION, "Tài khoản không ở trạng thái bị khóa");
        }

        userRepository.updateStatus(userId, UserStatus.ACTIVE);
        log.info("Admin {} action=USER_UNBAN target=USER:{} reason={}", admin.id(), userId, reason);

        return new AdminUnbanUserResponse(userId, UserStatus.ACTIVE);
    }

    private record CancelledOrderNotice(Long orderId, Long recipientId, String reason) {}
}
