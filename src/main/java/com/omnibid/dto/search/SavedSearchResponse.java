package com.omnibid.dto.search;

import java.math.BigDecimal;
import java.time.Instant;

public record SavedSearchResponse(
        Long id,
        String label,
        String queryText,
        Long categoryId,
        String categoryName,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        String sortBy,
        int useCount,
        Instant lastUsedAt,
        Instant createdAt,
        Instant updatedAt
) {}
