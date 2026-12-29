package com.omnibid.dto.category;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AdminCategoryResponse(
        Long id,
        String name,
        String slug,
        String icon,
        @JsonProperty("isSystem")
        boolean isSystem,
        long productCount,
        Long parentId,
        int displayOrder,
        long childCount,
        long activeAuctionCount
) {
}
