package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.admin.AdminShopDetailResponse;
import com.omnibid.dto.admin.AdminShopItemResponse;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.SellerTier;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.ReputationCalculator;
import com.omnibid.service.admin.AdminAuditService;
import com.omnibid.service.admin.AdminShopService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminShopServiceImpl implements AdminShopService {

    private static final BigDecimal ZERO_AVG = new BigDecimal("0.00");
    private static final BigDecimal ZERO_WEIGHTED = new BigDecimal("0.000");
    private static final Set<String> SHOP_SORT_FIELDS = Set.of(
            "createdAt", "id", "shopName", "weightedScore", "ratingAvg", "ratingCount", "completedOrdersCount"
    );

    private final ShopRepository shopRepository;
    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final NotificationService notificationService;
    private final AdminAuditService adminAuditService;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminShopItemResponse> getShops(
            CurrentUser admin,
            String keyword,
            Boolean isActive,
            SellerTier tier,
            Pageable pageable
    ) {
        AdminServiceSupport.requireAdmin(admin);
        SortWhitelist.validate(pageable, SHOP_SORT_FIELDS);
        String escaped = AdminServiceSupport.normalizeKeyword(keyword);

        if (tier == null) {
            Page<Shop> page = shopRepository.findAdminShops(escaped, isActive, pageable);
            Map<Long, User> owners = loadOwners(page.getContent());
            return PageResponse.from(page, s -> toItemResponse(s, owners.get(s.getOwnerId())));
        }

        Sort sort = pageable.getSort().isSorted()
                ? pageable.getSort()
                : Sort.by(Sort.Direction.DESC, "createdAt");
        Page<Shop> allMatched = shopRepository.findAdminShops(escaped, isActive, PageRequest.of(0, 5000, sort));
        Map<Long, User> owners = loadOwners(allMatched.getContent());

        List<AdminShopItemResponse> filtered = allMatched.getContent().stream()
                .map(s -> toItemResponse(s, owners.get(s.getOwnerId())))
                .filter(item -> item.sellerTier() == tier)
                .toList();

        int pageIdx = Math.max(0, pageable.getPageNumber());
        int pageSize = Math.max(1, pageable.getPageSize());
        int from = Math.min(pageIdx * pageSize, filtered.size());
        int to = Math.min(from + pageSize, filtered.size());
        int totalPages = (int) Math.ceil((double) filtered.size() / pageSize);

        return PageResponse.<AdminShopItemResponse>builder()
                .content(filtered.subList(from, to))
                .page(pageIdx)
                .size(pageSize)
                .totalElements(filtered.size())
                .totalPages(totalPages)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public AdminShopDetailResponse getShopById(CurrentUser admin, Long shopId) {
        AdminServiceSupport.requireAdmin(admin);
        Shop shop = loadShop(shopId);
        return buildDetail(shop);
    }

    @Override
    @Transactional
    public AdminShopDetailResponse deactivateShop(CurrentUser admin, Long shopId, String reason) {
        AdminServiceSupport.requireAdmin(admin);
        String trimmed = reason != null ? reason.trim() : "";
        if (trimmed.length() < 5 || trimmed.length() > 500) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Lý do vô hiệu hóa phải từ 5 đến 500 ký tự",
                    Map.of("fields", Map.of("reason", "Lý do vô hiệu hóa phải từ 5 đến 500 ký tự"))
            );
        }

        Shop shop = loadShop(shopId);
        if (!shop.isActive()) {
            throw new BusinessException(ErrorCode.SHOP_ALREADY_INACTIVE);
        }

        Instant now = Instant.now(clock);
        shop.setActive(false);
        shop.setDeactivatedReason(trimmed);
        shop.setDeactivatedAt(now);
        Shop saved = shopRepository.saveAndFlush(shop);

        adminAuditService.record(admin.id(), "SHOP_DEACTIVATE", "SHOP", saved.getId(), trimmed);

        try {
            notificationService.notify(
                    saved.getOwnerId(),
                    NotificationType.ACCOUNT_WARNING,
                    "Gian hàng của bạn đã bị tạm ẩn",
                    "Gian hàng \"" + saved.getShopName() + "\" đã bị quản trị viên vô hiệu hóa. Lý do: " + trimmed + ".",
                    "USER",
                    saved.getOwnerId()
            );
        } catch (Exception ex) {
            log.warn("Failed to enqueue notification for shop deactivation shopId={}: {}", shopId, ex.getMessage());
        }

        log.info("Admin {} action=SHOP_DEACTIVATE target=SHOP:{} reason={}", admin.id(), shopId, trimmed);
        return buildDetail(saved);
    }

    @Override
    @Transactional
    public AdminShopDetailResponse reactivateShop(CurrentUser admin, Long shopId, String note) {
        AdminServiceSupport.requireAdmin(admin);
        Shop shop = loadShop(shopId);
        if (shop.isActive()) {
            throw new BusinessException(ErrorCode.SHOP_ALREADY_ACTIVE);
        }

        shop.setActive(true);
        shop.setDeactivatedReason(null);
        shop.setDeactivatedAt(null);
        Shop saved = shopRepository.saveAndFlush(shop);

        String trimmedNote = (note != null && !note.isBlank()) ? note.trim() : null;
        adminAuditService.record(admin.id(), "SHOP_REACTIVATE", "SHOP", saved.getId(), trimmedNote);

        log.info("Admin {} action=SHOP_REACTIVATE target=SHOP:{} note={}", admin.id(), shopId, trimmedNote);
        return buildDetail(saved);
    }

    private Shop loadShop(Long shopId) {
        return shopRepository.findById(shopId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy gian hàng"));
    }

    private Map<Long, User> loadOwners(List<Shop> shops) {
        if (shops.isEmpty()) {
            return Map.of();
        }
        Set<Long> ownerIds = shops.stream().map(Shop::getOwnerId).collect(Collectors.toSet());
        return userRepository.findAllById(ownerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    private AdminShopItemResponse toItemResponse(Shop shop, User owner) {
        int warnings = owner != null ? owner.getWarningCount() : 0;
        SellerTier tier = ReputationCalculator.resolveSellerTier(
                shop.getCompletedOrdersCount(), shop.getRatingCount(), shop.getWeightedScore(), warnings
        );
        return new AdminShopItemResponse(
                shop.getId(),
                shop.getOwnerId(),
                owner != null ? owner.getFullName() : null,
                owner != null ? owner.getEmail() : null,
                owner != null ? owner.getStatus() : null,
                warnings,
                shop.getShopName(),
                shop.getSlug(),
                shop.getRatingAvg() != null ? shop.getRatingAvg() : ZERO_AVG,
                shop.getRatingCount(),
                shop.getWeightedScore() != null ? shop.getWeightedScore() : ZERO_WEIGHTED,
                shop.getCompletedOrdersCount(),
                tier,
                shop.isActive(),
                shop.getDeactivatedReason(),
                shop.getDeactivatedAt(),
                shop.getCreatedAt()
        );
    }

    private AdminShopDetailResponse buildDetail(Shop shop) {
        User owner = userRepository.findById(shop.getOwnerId()).orElse(null);
        long openAuctionCount = auctionRepository.countBySellerIdAndStatusIn(
                shop.getOwnerId(), AdminServiceSupport.OPEN_AUCTION_STATUSES
        );
        int warnings = owner != null ? owner.getWarningCount() : 0;
        SellerTier tier = ReputationCalculator.resolveSellerTier(
                shop.getCompletedOrdersCount(), shop.getRatingCount(), shop.getWeightedScore(), warnings
        );
        return new AdminShopDetailResponse(
                shop.getId(),
                shop.getOwnerId(),
                owner != null ? owner.getFullName() : null,
                owner != null ? owner.getEmail() : null,
                owner != null ? owner.getStatus() : null,
                warnings,
                shop.getShopName(),
                shop.getSlug(),
                shop.getDescription(),
                shop.getBannerUrl(),
                shop.getRatingAvg() != null ? shop.getRatingAvg() : ZERO_AVG,
                shop.getRatingCount(),
                shop.getWeightedScore() != null ? shop.getWeightedScore() : ZERO_WEIGHTED,
                shop.getCompletedOrdersCount(),
                openAuctionCount,
                tier,
                shop.isActive(),
                shop.getDeactivatedReason(),
                shop.getDeactivatedAt(),
                shop.getCreatedAt()
        );
    }
}
