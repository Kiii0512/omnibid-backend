package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminShopDetailResponse;
import com.omnibid.dto.admin.AdminShopItemResponse;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.SellerTier;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.admin.impl.AdminShopServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminShopServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-10T09:00:00Z");

    @Mock private ShopRepository shopRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private NotificationService notificationService;
    @Mock private AdminAuditService adminAuditService;

    private AdminShopServiceImpl service;
    private CurrentUser admin;

    @BeforeEach
    void setUp() {
        service = new AdminShopServiceImpl(
                shopRepository,
                userRepository,
                auctionRepository,
                notificationService,
                adminAuditService,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        admin = new CurrentUser(99L, true);
    }

    @Test
    @DisplayName("getShops: lọc đúng isActive, keyword và SellerTier (TOP_RATED vs NEW), hiển thị cả shop bị tắt/chủ BANNED")
    void getShops_FiltersByTierAndIncludesInactiveOrBanned() {
        Shop topShop = Shop.builder()
                .id(1L).ownerId(10L).shopName("Top Shop").slug("top-shop")
                .ratingAvg(new BigDecimal("4.90")).ratingCount(12).weightedScore(new BigDecimal("4.750"))
                .completedOrdersCount(25).isActive(true).createdAt(NOW).build();
        Shop inactiveNew = Shop.builder()
                .id(2L).ownerId(20L).shopName("Hidden Shop").slug("hidden-shop")
                .ratingAvg(new BigDecimal("0.00")).ratingCount(0).weightedScore(new BigDecimal("0.000"))
                .completedOrdersCount(0).isActive(false).deactivatedReason("Vi phạm")
                .createdAt(NOW).build();

        User owner1 = User.builder().id(10L).fullName("Seller Top").email("top@x.com")
                .role(UserRole.USER).status(UserStatus.ACTIVE).warningCount(0).build();
        User owner2 = User.builder().id(20L).fullName("Seller Banned").email("ban@x.com")
                .role(UserRole.USER).status(UserStatus.BANNED).warningCount(3).build();

        when(shopRepository.findAdminShops(any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(topShop, inactiveNew)));
        when(userRepository.findAllById(any())).thenReturn(List.of(owner1, owner2));

        PageResponse<AdminShopItemResponse> all = service.getShops(admin, null, null, null, PageRequest.of(0, 20));
        assertThat(all.getContent()).hasSize(2);
        assertThat(all.getContent().get(1).isActive()).isFalse();
        assertThat(all.getContent().get(1).ownerStatus()).isEqualTo(UserStatus.BANNED);

        PageResponse<AdminShopItemResponse> onlyTop = service.getShops(
                admin, null, null, SellerTier.TOP_RATED, PageRequest.of(0, 20)
        );
        assertThat(onlyTop.getContent()).hasSize(1);
        assertThat(onlyTop.getContent().get(0).id()).isEqualTo(1L);
        assertThat(onlyTop.getContent().get(0).sellerTier()).isEqualTo(SellerTier.TOP_RATED);
    }

    @Test
    @DisplayName("deactivateShop & reactivateShop: cập nhật trạng thái, ghi audit, gửi noti và chặn gọi lặp 409")
    void deactivateAndReactivate_AuditNotifyAndStateGuards() {
        Shop shop = Shop.builder()
                .id(5L).ownerId(10L).shopName("Shop Test").slug("shop-test")
                .isActive(true).completedOrdersCount(2).build();
        User owner = User.builder().id(10L).fullName("Owner").email("o@x.com").status(UserStatus.ACTIVE).build();

        when(shopRepository.findById(5L)).thenReturn(Optional.of(shop));
        when(shopRepository.saveAndFlush(any(Shop.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(10L)).thenReturn(Optional.of(owner));
        when(auctionRepository.countBySellerIdAndStatusIn(eq(10L), any())).thenReturn(2L);

        AdminShopDetailResponse deactivated = service.deactivateShop(admin, 5L, "Bán hàng giả mạo nhiều lần");
        assertThat(deactivated.isActive()).isFalse();
        assertThat(deactivated.deactivatedReason()).isEqualTo("Bán hàng giả mạo nhiều lần");
        assertThat(deactivated.deactivatedAt()).isEqualTo(NOW);
        assertThat(deactivated.openAuctionCount()).isEqualTo(2L);
        verify(adminAuditService).record(99L, "SHOP_DEACTIVATE", "SHOP", 5L, "Bán hàng giả mạo nhiều lần");
        verify(notificationService).notify(
                eq(10L), eq(NotificationType.ACCOUNT_WARNING), anyString(), anyString(), eq("USER"), eq(10L)
        );

        // Repeat deactivate -> 409 SHOP_ALREADY_INACTIVE
        assertThatThrownBy(() -> service.deactivateShop(admin, 5L, "Lý do lặp lại"))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.SHOP_ALREADY_INACTIVE);

        // Reactivate clears reason/timestamp and records audit
        AdminShopDetailResponse reactivated = service.reactivateShop(admin, 5L, "Đã khắc phục");
        assertThat(reactivated.isActive()).isTrue();
        assertThat(reactivated.deactivatedReason()).isNull();
        assertThat(reactivated.deactivatedAt()).isNull();
        verify(adminAuditService).record(99L, "SHOP_REACTIVATE", "SHOP", 5L, "Đã khắc phục");

        // Repeat reactivate -> 409 SHOP_ALREADY_ACTIVE
        assertThatThrownBy(() -> service.reactivateShop(admin, 5L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.SHOP_ALREADY_ACTIVE);
    }
}
