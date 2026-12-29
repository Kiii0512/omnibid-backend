package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.category.AdminCategoryResponse;
import com.omnibid.dto.category.CategoryRequest;
import com.omnibid.dto.category.CategoryResponse;
import com.omnibid.entity.Category;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.impl.CategoryServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    private static final Long ADMIN_ID = 9L;
    private final CurrentUser adminUser = new CurrentUser(ADMIN_ID, true);
    private final CurrentUser normalUser = new CurrentUser(2L, false);

    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private AuctionRepository auctionRepository;

    private CategoryServiceImpl categoryService;

    @BeforeEach
    void setUp() {
        categoryService = new CategoryServiceImpl(categoryRepository, productRepository, auctionRepository);
    }

    @Test
    @DisplayName("UT-ADM-15: Tạo danh mục — name = 'Đồng hồ Cổ' -> slug = 'dong-ho-co', displayOrder mặc định 0")
    void createCategory_VietnameseName_GeneratesCleanSlug() {
        when(categoryRepository.existsBySlug("dong-ho-co")).thenReturn(false);
        Category saved = Category.builder()
                .id(1L)
                .name("Đồng hồ Cổ")
                .slug("dong-ho-co")
                .icon("watch")
                .displayOrder(0)
                .build();
        when(categoryRepository.save(any(Category.class))).thenReturn(saved);

        CategoryRequest request = new CategoryRequest("Đồng hồ Cổ", null, "watch");
        AdminCategoryResponse response = categoryService.createCategory(adminUser, request);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.slug()).isEqualTo("dong-ho-co");
        assertThat(response.name()).isEqualTo("Đồng hồ Cổ");
        assertThat(response.icon()).isEqualTo("watch");
        assertThat(response.productCount()).isZero();
        assertThat(response.parentId()).isNull();
        assertThat(response.displayOrder()).isZero();
        assertThat(response.childCount()).isZero();
        assertThat(response.activeAuctionCount()).isZero();

        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryRepository).save(captor.capture());
        assertThat(captor.getValue().getSlug()).isEqualTo("dong-ho-co");
        assertThat(captor.getValue().getDisplayOrder()).isZero();
    }

    @Test
    @DisplayName("UT-ADM-16: Danh mục trùng slug -> 400 VALIDATION_ERROR; xóa danh mục có Product -> 409 CATEGORY_IN_USE")
    void createCategory_DuplicateSlug_And_DeleteCategory_InUse_ThrowsExpectedExceptions() {
        when(categoryRepository.existsBySlug("dong-ho-co")).thenReturn(true);
        CategoryRequest request = new CategoryRequest("Đồng hồ Cổ", null, null);

        assertThatThrownBy(() -> categoryService.createCategory(adminUser, request))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.VALIDATION_ERROR);

        Category cat = Category.builder().id(5L).name("Dien thoai").slug("dien-thoai").build();
        when(categoryRepository.findById(5L)).thenReturn(Optional.of(cat));
        when(categoryRepository.existsByParentId(5L)).thenReturn(false);
        when(productRepository.existsByCategoryId(5L)).thenReturn(true);

        assertThatThrownBy(() -> categoryService.deleteCategory(adminUser, 5L))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.CATEGORY_IN_USE);

        when(productRepository.existsByCategoryId(5L)).thenReturn(false);
        categoryService.deleteCategory(adminUser, 5L);

        verify(categoryRepository).delete(cat);
    }

    @Test
    @DisplayName("Normal user cannot modify categories -> 403 FORBIDDEN")
    void categoryModification_NormalUser_ThrowsForbidden() {
        CategoryRequest request = new CategoryRequest("May tinh", null, "laptop");
        assertThatThrownBy(() -> categoryService.createCategory(normalUser, request))
                .isInstanceOf(BusinessException.class)
                .matches(e -> ((BusinessException) e).getCode() == ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("getCategories luôn sắp xếp isSystem ASC, displayOrder ASC, name ASC và cộng dồn activeAuctionCount từ con lên cha")
    void getCategories_SortsByHierarchyAndAggregatesActiveAuctionCount() {
        Category parent = Category.builder().id(10L).name("Công nghệ").slug("cong-nghe").icon("smartphone")
                .isSystem(false).displayOrder(1).build();
        Category childA = Category.builder().id(11L).name("Điện thoại").slug("dien-thoai").icon("smartphone")
                .isSystem(false).parent(parent).displayOrder(1).build();
        Category childB = Category.builder().id(12L).name("Laptop").slug("laptop").icon("laptop")
                .isSystem(false).parent(parent).displayOrder(2).build();
        Category other = Category.builder().id(7L).name("Khác").slug("khac").icon("shapes")
                .isSystem(true).displayOrder(999).build();

        when(categoryRepository.searchByKeyword(eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(parent, childA, childB, other)));
        when(auctionRepository.countActiveAuctionsGroupedByCategory()).thenReturn(List.of(
                new Object[]{10L, 1L},
                new Object[]{11L, 3L},
                new Object[]{12L, 2L},
                new Object[]{7L, 4L}
        ));
        when(categoryRepository.findChildIdAndParentIdByParentIdIn(List.of(10L, 7L))).thenReturn(List.of(
                new Object[]{11L, 10L},
                new Object[]{12L, 10L}
        ));

        Pageable requested = PageRequest.of(0, 50, Sort.by(Sort.Direction.ASC, "name"));
        PageResponse<CategoryResponse> res = categoryService.getCategories(null, requested);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(categoryRepository).searchByKeyword(eq(null), pageableCaptor.capture());
        List<Sort.Order> orders = pageableCaptor.getValue().getSort().toList();
        assertThat(orders).containsExactly(
                Sort.Order.asc("isSystem"),
                Sort.Order.asc("displayOrder"),
                Sort.Order.asc("name")
        );

        assertThat(res.getContent()).hasSize(4);
        assertThat(res.getContent().get(0).id()).isEqualTo(10L);
        assertThat(res.getContent().get(0).parentId()).isNull();
        assertThat(res.getContent().get(0).activeAuctionCount()).isEqualTo(6L);
        assertThat(res.getContent().get(1).parentId()).isEqualTo(10L);
        assertThat(res.getContent().get(1).activeAuctionCount()).isEqualTo(3L);
        assertThat(res.getContent().get(2).activeAuctionCount()).isEqualTo(2L);
        assertThat(res.getContent().get(3).isSystem()).isTrue();
        assertThat(res.getContent().get(3).activeAuctionCount()).isEqualTo(4L);
    }

    @Test
    @DisplayName("getAdminCategories trả đúng childCount và activeAuctionCount cộng dồn")
    void getAdminCategories_ReturnsChildCountAndAggregatedActiveAuctions() {
        Category parent = Category.builder().id(10L).name("Công nghệ").slug("cong-nghe").icon("smartphone")
                .isSystem(false).displayOrder(1).build();
        when(categoryRepository.searchByKeyword(eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(parent)));
        when(productRepository.countGroupedByCategoryIdIn(List.of(10L))).thenReturn(List.of());
        when(auctionRepository.countActiveAuctionsGroupedByCategory()).thenReturn(List.of(
                new Object[]{11L, 5L},
                new Object[]{12L, 2L}
        ));
        when(categoryRepository.findChildIdAndParentIdByParentIdIn(List.of(10L))).thenReturn(List.of(
                new Object[]{11L, 10L},
                new Object[]{12L, 10L}
        ));

        PageResponse<AdminCategoryResponse> res = categoryService.getAdminCategories(
                adminUser, null, PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "name"))
        );

        assertThat(res.getContent()).hasSize(1);
        AdminCategoryResponse item = res.getContent().get(0);
        assertThat(item.childCount()).isEqualTo(2L);
        assertThat(item.activeAuctionCount()).isEqualTo(7L);
        assertThat(item.displayOrder()).isEqualTo(1);
    }

    @Test
    @DisplayName("Chặn tạo danh mục cấp 3 -> 400 CATEGORY_MAX_DEPTH_EXCEEDED")
    void createCategory_DepthThree_Throws400() {
        Category root = Category.builder().id(10L).name("Công nghệ").slug("cong-nghe").build();
        Category child = Category.builder().id(11L).name("Điện thoại").slug("dien-thoai").parent(root).build();
        when(categoryRepository.existsBySlug("iphone")).thenReturn(false);
        when(categoryRepository.findById(11L)).thenReturn(Optional.of(child));

        CategoryRequest req = new CategoryRequest("iPhone", "iphone", "smartphone", 11L, 1);
        assertThatThrownBy(() -> categoryService.createCategory(adminUser, req))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CATEGORY_MAX_DEPTH_EXCEEDED);
    }

    @Test
    @DisplayName("Chặn gắn con vào Khác và chặn đặt parentId cho Khác -> 409 SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED")
    void categoryHierarchy_WithSystemCategory_Throws409() {
        Category other = Category.builder().id(7L).name("Khác").slug("khac").icon("shapes").isSystem(true).build();
        when(categoryRepository.existsBySlug("con-cua-khac")).thenReturn(false);
        when(categoryRepository.findById(7L)).thenReturn(Optional.of(other));

        CategoryRequest childOfOther = new CategoryRequest("Con của Khác", "con-cua-khac", "shapes", 7L, 1);
        assertThatThrownBy(() -> categoryService.createCategory(adminUser, childOfOther))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED);

        CategoryRequest setParentOnOther = new CategoryRequest("Khác", "khac", "shapes", 10L, 999);
        assertThatThrownBy(() -> categoryService.updateCategory(adminUser, 7L, setParentOnOther))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED);
    }

    @Test
    @DisplayName("Chặn tự trỏ parentId vào chính mình và chặn biến cha đang có con thành con -> 400 CATEGORY_INVALID_PARENT")
    void updateCategory_SelfParentOrParentWithChildren_Throws400() {
        Category root = Category.builder().id(10L).name("Công nghệ").slug("cong-nghe").displayOrder(1).build();
        Category anotherRoot = Category.builder().id(20L).name("Xe cộ").slug("xe-co").displayOrder(7).build();
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(root));
        when(categoryRepository.existsBySlugAndIdNot("cong-nghe", 10L)).thenReturn(false);

        CategoryRequest selfParent = new CategoryRequest("Công nghệ", "cong-nghe", "smartphone", 10L, null);
        assertThatThrownBy(() -> categoryService.updateCategory(adminUser, 10L, selfParent))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CATEGORY_INVALID_PARENT);

        when(categoryRepository.findById(20L)).thenReturn(Optional.of(anotherRoot));
        when(categoryRepository.existsByParentId(10L)).thenReturn(true);

        CategoryRequest demoteParent = new CategoryRequest("Công nghệ", "cong-nghe", "smartphone", 20L, null);
        assertThatThrownBy(() -> categoryService.updateCategory(adminUser, 10L, demoteParent))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CATEGORY_INVALID_PARENT);
    }

    @Test
    @DisplayName("Chặn xóa danh mục cha đang có danh mục con -> 409 CATEGORY_HAS_CHILDREN")
    void deleteCategory_WithChildren_Throws409() {
        Category parent = Category.builder().id(10L).name("Công nghệ").slug("cong-nghe").build();
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(parent));
        when(categoryRepository.existsByParentId(10L)).thenReturn(true);

        assertThatThrownBy(() -> categoryService.deleteCategory(adminUser, 10L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.CATEGORY_HAS_CHILDREN);

        verify(categoryRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Chặn xóa danh mục hệ thống Khác -> 409 SYSTEM_CATEGORY_CANNOT_BE_DELETED")
    void deleteCategory_SystemCategory_Throws409() {
        Category other = Category.builder().id(7L).name("Khác").slug("khac").icon("shapes").isSystem(true).build();
        when(categoryRepository.findById(7L)).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> categoryService.deleteCategory(adminUser, 7L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.SYSTEM_CATEGORY_CANNOT_BE_DELETED);

        verify(categoryRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Chặn đổi slug danh mục hệ thống Khác; giữ nguyên displayOrder nếu request.displayOrder == null")
    void updateCategory_SystemCategorySlugProtectionAndKeepDisplayOrder() {
        Category other = Category.builder().id(7L).name("Khác").slug("khac").icon("shapes")
                .isSystem(true).displayOrder(999).build();
        when(categoryRepository.findById(7L)).thenReturn(Optional.of(other));

        CategoryRequest changeSlugReq = new CategoryRequest("Khác", "other-items", "shapes");
        assertThatThrownBy(() -> categoryService.updateCategory(adminUser, 7L, changeSlugReq))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.SYSTEM_CATEGORY_SLUG_IMMUTABLE);

        when(categoryRepository.save(any(Category.class))).thenAnswer(inv -> inv.getArgument(0));
        when(productRepository.countByCategoryId(7L)).thenReturn(3L);
        when(categoryRepository.countByParentId(7L)).thenReturn(0L);
        when(auctionRepository.countActiveAuctionsInSubtree(7L)).thenReturn(2L);

        CategoryRequest editIconReq = new CategoryRequest("Khác", "khac", "package");
        AdminCategoryResponse updated = categoryService.updateCategory(adminUser, 7L, editIconReq);

        assertThat(updated.slug()).isEqualTo("khac");
        assertThat(updated.icon()).isEqualTo("package");
        assertThat(updated.isSystem()).isTrue();
        assertThat(updated.displayOrder()).isEqualTo(999);
        assertThat(updated.activeAuctionCount()).isEqualTo(2L);
    }

    @Test
    @DisplayName("Jackson serialize CategoryResponse và AdminCategoryResponse giữ đúng tên trường JSON mới")
    void categoryResponse_JacksonSerializesExactFields() {
        JsonMapper mapper = JsonMapper.builder().build();
        String pubJson = mapper.writeValueAsString(
                new CategoryResponse(7L, "Khác", "khac", "shapes", true, null, 999, 4L)
        );
        String admJson = mapper.writeValueAsString(
                new AdminCategoryResponse(10L, "Công nghệ", "cong-nghe", "smartphone", false, 0L, null, 1, 5L, 8L)
        );

        assertThat(pubJson)
                .contains("\"isSystem\":true")
                .contains("\"parentId\":null")
                .contains("\"displayOrder\":999")
                .contains("\"activeAuctionCount\":4")
                .doesNotContain("\"system\":");
        assertThat(admJson)
                .contains("\"isSystem\":false")
                .contains("\"displayOrder\":1")
                .contains("\"childCount\":5")
                .contains("\"activeAuctionCount\":8")
                .doesNotContain("\"system\":");

        CategoryRequest parsed = mapper.readValue("{\"name\":\"Laptop\",\"icon\":\"laptop\",\"parentId\":10,\"displayOrder\":2}", CategoryRequest.class);
        assertThat(parsed.parentId()).isEqualTo(10L);
        assertThat(parsed.displayOrder()).isEqualTo(2);
    }

    @Test
    @DisplayName("Regression: CategoryRepository dùng @Query tường minh với c.parent.id và Category.getParentId() có @Transient")
    void categoryRepositoryAndEntity_ExplicitParentIdJpqlAndTransientGetter() throws NoSuchMethodException {
        var existsQuery = CategoryRepository.class
                .getMethod("existsByParentId", Long.class)
                .getAnnotation(org.springframework.data.jpa.repository.Query.class);
        var countQuery = CategoryRepository.class
                .getMethod("countByParentId", Long.class)
                .getAnnotation(org.springframework.data.jpa.repository.Query.class);
        var childrenQuery = CategoryRepository.class
                .getMethod("findChildIdAndParentIdByParentIdIn", java.util.Collection.class)
                .getAnnotation(org.springframework.data.jpa.repository.Query.class);

        assertThat(existsQuery).isNotNull();
        assertThat(existsQuery.value()).contains("c.parent.id").doesNotContain("c.parentId");
        assertThat(countQuery).isNotNull();
        assertThat(countQuery.value()).contains("c.parent.id").doesNotContain("c.parentId");
        assertThat(childrenQuery).isNotNull();
        assertThat(childrenQuery.value()).contains("c.parent.id").doesNotContain("c.parentId");

        var getParentIdMethod = Category.class.getMethod("getParentId");
        assertThat(getParentIdMethod.getAnnotation(jakarta.persistence.Transient.class)).isNotNull();
        assertThat(Category.builder().id(1L).name("Root").slug("root").build().getParentId()).isNull();
    }
}
