package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.search.CreateSavedSearchRequest;
import com.omnibid.dto.search.SavedSearchResponse;
import com.omnibid.entity.Category;
import com.omnibid.entity.SavedSearch;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.SavedSearchRepository;
import com.omnibid.service.SavedSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SavedSearchServiceImpl implements SavedSearchService {

    private static final Set<String> ALLOWED_SORT_BY = Set.of(
            "endTime,asc",
            "createdAt,desc",
            "currentPrice,asc",
            "currentPrice,desc",
            "sellerRating,desc"
    );

    private final SavedSearchRepository savedSearchRepository;
    private final CategoryRepository categoryRepository;
    private final AppProperties appProperties;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public List<SavedSearchResponse> getMySavedSearches(Long userId) {
        List<SavedSearch> items = savedSearchRepository.findByUserIdOrdered(userId);
        if (items.isEmpty()) {
            return List.of();
        }
        Set<Long> categoryIds = items.stream()
                .map(SavedSearch::getCategoryId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> categoryNames = categoryIds.isEmpty()
                ? Collections.emptyMap()
                : categoryRepository.findAllById(categoryIds).stream()
                        .collect(Collectors.toMap(Category::getId, Category::getName, (a, b) -> a));

        return items.stream()
                .map(s -> toResponse(s, categoryNames.get(s.getCategoryId())))
                .toList();
    }

    @Override
    @Transactional
    public SavedSearchResponse createSavedSearch(Long userId, CreateSavedSearchRequest request) {
        String queryText = normalizeText(request.queryText());
        Long categoryId = request.categoryId();
        BigDecimal minPrice = request.minPrice();
        BigDecimal maxPrice = request.maxPrice();
        String sortBy = normalizeText(request.sortBy());

        if (queryText == null && categoryId == null && minPrice == null && maxPrice == null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Vui lòng nhập ít nhất một tiêu chí tìm kiếm (từ khóa, danh mục hoặc khoảng giá)"
            );
        }

        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Giá tối thiểu không được lớn hơn giá tối đa",
                    Map.of("fields", Map.of("minPrice", "Giá tối thiểu không được lớn hơn giá tối đa"))
            );
        }

        if (sortBy != null && !ALLOWED_SORT_BY.contains(sortBy)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Tiêu chí sắp xếp không hợp lệ",
                    Map.of("fields", Map.of("sortBy", "Chỉ hỗ trợ: " + String.join(", ", ALLOWED_SORT_BY)))
            );
        }

        String categoryName = null;
        if (categoryId != null) {
            Category category = categoryRepository.findById(categoryId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy danh mục"));
            categoryName = category.getName();
        }

        int maxPerUser = Math.max(1, appProperties.getSavedSearch().getMaxPerUser());
        if (savedSearchRepository.countByUserId(userId) >= maxPerUser) {
            throw new BusinessException(
                    ErrorCode.SAVED_SEARCH_LIMIT_EXCEEDED,
                    "Bạn chỉ có thể lưu tối đa " + maxPerUser + " bộ lọc tìm kiếm"
            );
        }

        String label = resolveLabel(request.label(), queryText, categoryName, minPrice, maxPrice);

        SavedSearch entity = SavedSearch.builder()
                .userId(userId)
                .label(label)
                .queryText(queryText)
                .categoryId(categoryId)
                .minPrice(minPrice)
                .maxPrice(maxPrice)
                .sortBy(sortBy)
                .useCount(0)
                .build();

        SavedSearch saved = savedSearchRepository.saveAndFlush(entity);
        return toResponse(saved, categoryName);
    }

    @Override
    @Transactional
    public SavedSearchResponse useSavedSearch(Long userId, Long savedSearchId) {
        SavedSearch entity = getOwned(userId, savedSearchId);
        entity.setUseCount(entity.getUseCount() + 1);
        entity.setLastUsedAt(Instant.now(clock));
        SavedSearch saved = savedSearchRepository.saveAndFlush(entity);
        String categoryName = saved.getCategoryId() != null
                ? categoryRepository.findById(saved.getCategoryId()).map(Category::getName).orElse(null)
                : null;
        return toResponse(saved, categoryName);
    }

    @Override
    @Transactional
    public void deleteSavedSearch(Long userId, Long savedSearchId) {
        SavedSearch entity = getOwned(userId, savedSearchId);
        savedSearchRepository.delete(entity);
    }

    private SavedSearch getOwned(Long userId, Long id) {
        SavedSearch entity = savedSearchRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy bộ lọc tìm kiếm đã lưu"));
        if (!entity.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Bạn không có quyền thao tác với bộ lọc tìm kiếm này");
        }
        return entity;
    }

    private String resolveLabel(
            String rawLabel,
            String queryText,
            String categoryName,
            BigDecimal minPrice,
            BigDecimal maxPrice
    ) {
        String normalized = normalizeText(rawLabel);
        if (normalized != null) {
            return normalized.length() > 100 ? normalized.substring(0, 100) : normalized;
        }
        List<String> parts = new ArrayList<>();
        if (queryText != null) {
            parts.add(queryText);
        }
        if (categoryName != null) {
            parts.add(categoryName);
        }
        if (minPrice != null && maxPrice != null) {
            parts.add(NotificationTemplates.formatCurrency(minPrice) + " - " + NotificationTemplates.formatCurrency(maxPrice));
        } else if (minPrice != null) {
            parts.add("Từ " + NotificationTemplates.formatCurrency(minPrice));
        } else if (maxPrice != null) {
            parts.add("Đến " + NotificationTemplates.formatCurrency(maxPrice));
        }
        String joined = parts.isEmpty() ? "Tìm kiếm đã lưu" : String.join(" • ", parts);
        return joined.length() > 100 ? joined.substring(0, 100) : joined;
    }

    private String normalizeText(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }

    private SavedSearchResponse toResponse(SavedSearch s, String categoryName) {
        return new SavedSearchResponse(
                s.getId(),
                s.getLabel(),
                s.getQueryText(),
                s.getCategoryId(),
                categoryName,
                s.getMinPrice(),
                s.getMaxPrice(),
                s.getSortBy(),
                s.getUseCount(),
                s.getLastUsedAt(),
                s.getCreatedAt(),
                s.getUpdatedAt()
        );
    }
}
