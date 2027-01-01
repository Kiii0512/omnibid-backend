package com.omnibid.service;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.auction.AuctionSummaryResponse;
import com.omnibid.dto.review.ReviewSummaryPageResponse;
import com.omnibid.dto.shop.ShopBannerResponse;
import com.omnibid.dto.shop.ShopResponse;
import com.omnibid.dto.shop.UpdateShopRequest;
import com.omnibid.entity.Shop;
import com.omnibid.enums.AuctionStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

public interface ShopService {

    Shop ensureShopExistsForUser(Long ownerId);

    void incrementCompletedOrders(Long ownerId);

    void recomputeSellerStats(Long ownerId);

    PageResponse<ShopResponse> getPublicShops(String keyword, Pageable pageable);

    ShopResponse getPublicShop(String slugOrId);

    PageResponse<AuctionSummaryResponse> getShopAuctions(
            String slugOrId,
            AuctionStatus status,
            Long viewerId,
            Pageable pageable
    );

    ReviewSummaryPageResponse getShopReviews(String slugOrId, Pageable pageable);

    ShopResponse getMyShop(Long userId);

    ShopResponse updateMyShop(Long userId, UpdateShopRequest request);

    ShopBannerResponse updateShopBanner(Long userId, MultipartFile file);
}
