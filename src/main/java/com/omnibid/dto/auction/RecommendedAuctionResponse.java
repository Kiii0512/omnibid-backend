package com.omnibid.dto.auction;

import java.util.List;

public record RecommendedAuctionResponse(
        String mode,
        List<RecommendedAuctionItemResponse> items
) {
}
