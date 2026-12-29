package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.category.AdminCategoryResponse;
import com.omnibid.dto.category.CategoryRequest;
import com.omnibid.dto.category.CategoryResponse;
import com.omnibid.entity.Category;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.CategoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class CategoryServiceImpl implements CategoryService {

    private static final Set<String> CATEGORY_SORT_FIELDS = Set.of("id", "name", "slug", "createdAt", "displayOrder");

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final AuctionRepository auctionRepository;

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CategoryResponse> getCategories(String keyword, Pageable pageable) {
        SortWhitelist.validate(pageable, CATEGORY_SORT_FIELDS);
        String normalized = normalizeKeyword(keyword);
        Page<Category> page = categoryRepository.searchByKeyword(normalized, withHierarchyOrder(pageable));
        List<Category> categories = page.getContent();
        if (categories.isEmpty()) {
            return PageResponse.from(page, c -> null);
        }
        HierarchyMetrics metrics = loadHierarchyMetrics(categories);
        return PageResponse.from(page, c -> toCategoryResponse(c, metrics.activeAuctionCountFor(c)));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminCategoryResponse> getAdminCategories(CurrentUser admin, String keyword, Pageable pageable) {
        requireAdmin(admin);
        SortWhitelist.validate(pageable, CATEGORY_SORT_FIELDS);
        String normalized = normalizeKeyword(keyword);
        Page<Category> page = categoryRepository.searchByKeyword(normalized, withHierarchyOrder(pageable));

        List<Category> categories = page.getContent();
        if (categories.isEmpty()) {
            return PageResponse.from(page, c -> null);
        }

        List<Long> ids = categories.stream().map(Category::getId).toList();
        Map<Long, Long> productCounts = new HashMap<>();
        for (Object[] row : productRepository.countGroupedByCategoryIdIn(ids)) {
            if (row != null && row.length >= 2 && row[0] != null) {
                productCounts.put((Long) row[0], ((Number) row[1]).longValue());
            }
        }
        HierarchyMetrics metrics = loadHierarchyMetrics(categories);

        return PageResponse.from(page, c -> toAdminCategoryResponse(
                c,
                productCounts.getOrDefault(c.getId(), 0L),
                metrics.childCountFor(c),
                metrics.activeAuctionCountFor(c)
        ));
    }

    @Override
    @Transactional
    public AdminCategoryResponse createCategory(CurrentUser admin, CategoryRequest request) {
        requireAdmin(admin);

        String slug = resolveSlug(request);
        if (categoryRepository.existsBySlug(slug)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Slug danh mục '" + slug + "' đã tồn tại",
                    Map.of("fields", Map.of("slug", "Slug đã tồn tại"))
            );
        }

        Category parent = resolveParentForCreate(request.parentId());
        int displayOrder = request.displayOrder() != null ? request.displayOrder() : 0;

        Category category = Category.builder()
                .name(request.name().trim())
                .slug(slug)
                .icon(request.icon())
                .isSystem(false)
                .parent(parent)
                .displayOrder(displayOrder)
                .build();
        category = categoryRepository.save(category);

        log.info("Admin {} action=CATEGORY_CREATE target=CATEGORY:{} name={} slug={} parentId={}",
                admin.id(), category.getId(), category.getName(), category.getSlug(), category.getParentId());

        return toAdminCategoryResponse(category, 0L, 0L, 0L);
    }

    @Override
    @Transactional
    public AdminCategoryResponse updateCategory(CurrentUser admin, Long id, CategoryRequest request) {
        requireAdmin(admin);

        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy danh mục"));

        String slug;
        Category parent;
        if (category.isSystemCategory()) {
            if (request.slug() != null && !request.slug().isBlank()) {
                String requestedSlug = request.slug().trim().toLowerCase();
                if (!requestedSlug.equalsIgnoreCase(category.getSlug())) {
                    throw new BusinessException(ErrorCode.SYSTEM_CATEGORY_SLUG_IMMUTABLE);
                }
            }
            if (request.parentId() != null) {
                throw new BusinessException(ErrorCode.SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED);
            }
            slug = category.getSlug();
            parent = null;
        } else {
            slug = resolveSlug(request);
            if (categoryRepository.existsBySlugAndIdNot(slug, id)) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_ERROR,
                        "Slug danh mục '" + slug + "' đã tồn tại",
                        Map.of("fields", Map.of("slug", "Slug đã tồn tại"))
                );
            }
            parent = resolveParentForUpdate(id, request.parentId());
        }

        category.setName(request.name().trim());
        category.setSlug(slug);
        category.setIcon(request.icon());
        category.setParent(parent);
        if (request.displayOrder() != null) {
            category.setDisplayOrder(request.displayOrder());
        }
        category = categoryRepository.save(category);

        long productCount = productRepository.countByCategoryId(id);
        long childCount = categoryRepository.countByParentId(id);
        long activeAuctionCount = auctionRepository.countActiveAuctionsInSubtree(id);

        log.info("Admin {} action=CATEGORY_UPDATE target=CATEGORY:{} name={} slug={} parentId={}",
                admin.id(), category.getId(), category.getName(), category.getSlug(), category.getParentId());

        return toAdminCategoryResponse(category, productCount, childCount, activeAuctionCount);
    }

    @Override
    @Transactional
    public void deleteCategory(CurrentUser admin, Long id) {
        requireAdmin(admin);

        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy danh mục"));

        if (category.isSystemCategory()) {
            throw new BusinessException(ErrorCode.SYSTEM_CATEGORY_CANNOT_BE_DELETED);
        }

        if (categoryRepository.existsByParentId(id)) {
            throw new BusinessException(ErrorCode.CATEGORY_HAS_CHILDREN);
        }

        if (productRepository.existsByCategoryId(id)) {
            throw new BusinessException(ErrorCode.CATEGORY_IN_USE, "Không thể xóa danh mục đang có sản phẩm");
        }

        categoryRepository.delete(category);

        log.info("Admin {} action=CATEGORY_DELETE target=CATEGORY:{} name={}", admin.id(), id, category.getName());
    }

    public static String slugify(String input) {
        if (input == null) {
            return "";
        }
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD);
        String withoutDiacritics = normalized.replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        withoutDiacritics = withoutDiacritics.replace("đ", "d").replace("Đ", "d");
        return withoutDiacritics.toLowerCase()
                .replaceAll("[^a-z0-9\\s-]", "")
                .trim()
                .replaceAll("[\\s-]+", "-");
    }

    private Category resolveParentForCreate(Long parentId) {
        if (parentId == null) {
            return null;
        }
        Category parent = categoryRepository.findById(parentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy danh mục cha"));
        if (parent.isSystemCategory()) {
            throw new BusinessException(ErrorCode.SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED);
        }
        if (parent.getParentId() != null) {
            throw new BusinessException(ErrorCode.CATEGORY_MAX_DEPTH_EXCEEDED);
        }
        return parent;
    }

    private Category resolveParentForUpdate(Long categoryId, Long parentId) {
        if (parentId == null) {
            return null;
        }
        if (parentId.equals(categoryId)) {
            throw new BusinessException(ErrorCode.CATEGORY_INVALID_PARENT, "Danh mục không thể là danh mục cha của chính nó");
        }
        Category parent = resolveParentForCreate(parentId);
        if (categoryRepository.existsByParentId(categoryId)) {
            throw new BusinessException(
                    ErrorCode.CATEGORY_INVALID_PARENT,
                    "Không thể chuyển danh mục đang có danh mục con thành danh mục con"
            );
        }
        return parent;
    }

    private String resolveSlug(CategoryRequest request) {
        String slug = (request.slug() != null && !request.slug().isBlank())
                ? request.slug().trim().toLowerCase()
                : slugify(request.name());
        if (slug.isBlank()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Slug danh mục không hợp lệ",
                    Map.of("fields", Map.of("slug", "Slug không hợp lệ"))
            );
        }
        return slug;
    }

    private String normalizeKeyword(String keyword) {
        return com.omnibid.common.SearchKeywordUtils.escapeLike(keyword);
    }

    private void requireAdmin(CurrentUser admin) {
        if (admin == null || !admin.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Yêu cầu quyền quản trị viên");
        }
    }

    private Pageable withHierarchyOrder(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return pageable;
        }
        Sort base = Sort.by(Sort.Order.asc("isSystem"), Sort.Order.asc("displayOrder"));
        List<Sort.Order> extra = pageable.getSort().stream()
                .filter(o -> !"isSystem".equals(o.getProperty()) && !"displayOrder".equals(o.getProperty()))
                .toList();
        Sort effectiveSort = extra.isEmpty()
                ? base.and(Sort.by(Sort.Order.asc("name")))
                : base.and(Sort.by(extra));
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), effectiveSort);
    }

    private HierarchyMetrics loadHierarchyMetrics(List<Category> categories) {
        Map<Long, Long> directActiveCounts = new HashMap<>();
        List<Object[]> activeRows = auctionRepository.countActiveAuctionsGroupedByCategory();
        if (activeRows != null) {
            for (Object[] row : activeRows) {
                if (row != null && row.length >= 2 && row[0] != null) {
                    directActiveCounts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                }
            }
        }

        List<Long> rootIds = categories.stream()
                .filter(c -> c.getParentId() == null)
                .map(Category::getId)
                .toList();

        Map<Long, List<Long>> childIdsByParent = new HashMap<>();
        if (!rootIds.isEmpty()) {
            List<Object[]> childRows = categoryRepository.findChildIdAndParentIdByParentIdIn(rootIds);
            if (childRows != null) {
                for (Object[] row : childRows) {
                    if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                        Long childId = ((Number) row[0]).longValue();
                        Long parentId = ((Number) row[1]).longValue();
                        childIdsByParent.computeIfAbsent(parentId, k -> new ArrayList<>()).add(childId);
                    }
                }
            }
        }
        return new HierarchyMetrics(directActiveCounts, childIdsByParent);
    }

    private CategoryResponse toCategoryResponse(Category category, long activeAuctionCount) {
        return new CategoryResponse(
                category.getId(),
                category.getName(),
                category.getSlug(),
                category.getIcon(),
                category.isSystemCategory(),
                category.getParentId(),
                category.getDisplayOrder(),
                activeAuctionCount
        );
    }

    private AdminCategoryResponse toAdminCategoryResponse(
            Category category,
            long productCount,
            long childCount,
            long activeAuctionCount
    ) {
        return new AdminCategoryResponse(
                category.getId(),
                category.getName(),
                category.getSlug(),
                category.getIcon(),
                category.isSystemCategory(),
                productCount,
                category.getParentId(),
                category.getDisplayOrder(),
                childCount,
                activeAuctionCount
        );
    }

    private record HierarchyMetrics(
            Map<Long, Long> directActiveCounts,
            Map<Long, List<Long>> childIdsByParent
    ) {
        long childCountFor(Category category) {
            List<Long> children = childIdsByParent.get(category.getId());
            return children == null ? 0L : children.size();
        }

        long activeAuctionCountFor(Category category) {
            long total = directActiveCounts.getOrDefault(category.getId(), 0L);
            List<Long> children = childIdsByParent.get(category.getId());
            if (children != null) {
                for (Long childId : children) {
                    total += directActiveCounts.getOrDefault(childId, 0L);
                }
            }
            return total;
        }
    }
}
