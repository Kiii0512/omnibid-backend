package com.omnibid.service.admin;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminProductDetailResponse;
import com.omnibid.dto.admin.AdminProductItemResponse;
import com.omnibid.dto.admin.ProductHideResponse;
import com.omnibid.enums.ProductStatus;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

public interface AdminProductService {

    PageResponse<AdminProductItemResponse> getProducts(CurrentUser admin, String keyword, Long categoryId, ProductStatus status, Pageable pageable);

    AdminProductDetailResponse getProductById(CurrentUser admin, Long productId);

    ProductHideResponse hideProduct(CurrentUser admin, Long productId, String reason);
}
