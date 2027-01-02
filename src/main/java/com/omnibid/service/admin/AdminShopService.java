package com.omnibid.service.admin;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminShopDetailResponse;
import com.omnibid.dto.admin.AdminShopItemResponse;
import com.omnibid.enums.SellerTier;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

public interface AdminShopService {

    PageResponse<AdminShopItemResponse> getShops(
            CurrentUser admin,
            String keyword,
            Boolean isActive,
            SellerTier tier,
            Pageable pageable
    );

    AdminShopDetailResponse getShopById(CurrentUser admin, Long shopId);

    AdminShopDetailResponse deactivateShop(CurrentUser admin, Long shopId, String reason);

    AdminShopDetailResponse reactivateShop(CurrentUser admin, Long shopId, String note);
}
