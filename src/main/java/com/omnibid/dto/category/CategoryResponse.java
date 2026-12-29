package com.omnibid.dto.category;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CategoryResponse(
        Long id,
        String name,
        String slug,
        String icon,
        @JsonProperty("isSystem")
        boolean isSystem,
        Long parentId,
        int displayOrder,
        long activeAuctionCount
) {
}
