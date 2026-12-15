package com.omnibid.service.admin;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminAuctionDetailResponse;
import com.omnibid.dto.admin.AdminAuctionItemResponse;
import com.omnibid.dto.admin.AdminCancelAuctionRequest;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

public interface AdminAuctionService {

    PageResponse<AdminAuctionItemResponse> getAuctions(CurrentUser admin, String keyword, AuctionStatus status, Long sellerId, Pageable pageable);

    AdminAuctionDetailResponse getAuctionById(CurrentUser admin, Long auctionId);

    AdminAuctionDetailResponse cancelAuction(CurrentUser admin, Long auctionId, AdminCancelAuctionRequest request);
}
