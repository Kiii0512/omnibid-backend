package com.omnibid.repository.specification;

import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.Shop;
import com.omnibid.enums.AuctionStatus;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AuctionSpecificationTest {

    @SuppressWarnings({"unchecked", "rawtypes"})
    private CriteriaMocks setupCriteria(Class resultType) {
        Root<Auction> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Subquery<Long> subquery = mock(Subquery.class);
        Root<Product> productRoot = mock(Root.class);
        Path<Object> statusPath = mock(Path.class);
        Path<Object> endTimePath = mock(Path.class);
        Path<Object> productIdPath = mock(Path.class);
        Path<Object> sellerIdPath = mock(Path.class);
        Path<Object> productStatusPath = mock(Path.class);
        Path<Object> productEntityIdPath = mock(Path.class);
        Path<String> productTitlePath = mock(Path.class);
        Path<String> productCustomCategoryPath = mock(Path.class);

        when(query.getResultType()).thenReturn(resultType);
        when(query.subquery(Long.class)).thenReturn(subquery);
        when(subquery.from(Product.class)).thenReturn(productRoot);
        when(productRoot.get("id")).thenReturn(productEntityIdPath);
        when(productRoot.get("status")).thenReturn(productStatusPath);
        lenient().when(productRoot.<String>get("title")).thenReturn(productTitlePath);
        lenient().when(productRoot.<String>get("customCategoryName")).thenReturn(productCustomCategoryPath);

        when(root.get("status")).thenReturn(statusPath);
        when(root.get("endTime")).thenReturn(endTimePath);
        when(root.get("productId")).thenReturn(productIdPath);
        when(root.get("sellerId")).thenReturn(sellerIdPath);

        when(statusPath.in(any(java.util.Collection.class))).thenReturn(mock(Predicate.class));
        when(productIdPath.in(any(Expression.class))).thenReturn(mock(Predicate.class));
        when(cb.equal(any(Expression.class), any(Object.class))).thenReturn(mock(Predicate.class));
        when(cb.notEqual(any(Expression.class), any(Object.class))).thenReturn(mock(Predicate.class));
        when(cb.and(any(Predicate[].class))).thenReturn(mock(Predicate.class));

        return new CriteriaMocks(root, query, cb, statusPath, endTimePath, productTitlePath, productCustomCategoryPath);
    }

    @Test
    @DisplayName("publicFilter: không truyền status -> lọc status IN (ACTIVE, SCHEDULED)")
    void publicFilter_NoStatus_FiltersActiveAndScheduled() {
        CriteriaMocks m = setupCriteria(Auction.class);

        Specification<Auction> spec = AuctionSpecification.publicFilter(
                null, null, null, null, null, null, null
        );
        spec.toPredicate(m.root, m.query, m.cb);

        verify(m.statusPath).in(List.of(AuctionStatus.ACTIVE, AuctionStatus.SCHEDULED));
        verify(m.cb, never()).equal(eq(m.statusPath), any());
        verify(m.query, never()).orderBy(anyList());
    }

    @Test
    @DisplayName("publicFilter: truyền status cụ thể (ACTIVE/SCHEDULED/ENDED) -> lọc đúng trạng thái đó")
    void publicFilter_ExplicitStatus_FiltersExactStatus() {
        for (AuctionStatus status : List.of(AuctionStatus.ACTIVE, AuctionStatus.SCHEDULED, AuctionStatus.ENDED)) {
            CriteriaMocks m = setupCriteria(Auction.class);

            Specification<Auction> spec = AuctionSpecification.publicFilter(
                    null, null, null, null, status, null, null
            );
            spec.toPredicate(m.root, m.query, m.cb);

            verify(m.cb).equal(m.statusPath, status);
            verify(m.statusPath, never()).in(any(java.util.Collection.class));
        }
    }

    @Test
    @DisplayName("publicFilter: ưu tiên ACTIVE trước SCHEDULED rồi endTime ASC khi là data query")
    @SuppressWarnings("unchecked")
    void publicFilter_PrioritizeActiveFirst_AppliesCaseOrderByOnDataQuery() {
        CriteriaMocks m = setupCriteria(Auction.class);
        CriteriaBuilder.Case<Integer> caseExpr = mock(CriteriaBuilder.Case.class);
        Expression<Integer> priorityExpr = mock(Expression.class);
        Order priorityOrder = mock(Order.class);
        Order endTimeOrder = mock(Order.class);

        when(m.cb.<Integer>selectCase()).thenReturn(caseExpr);
        when(caseExpr.when(any(Expression.class), eq(Integer.valueOf(0)))).thenReturn(caseExpr);
        when(caseExpr.otherwise(Integer.valueOf(1))).thenReturn(priorityExpr);
        when(m.cb.asc(priorityExpr)).thenReturn(priorityOrder);
        when(m.cb.asc(m.endTimePath)).thenReturn(endTimeOrder);

        Specification<Auction> spec = AuctionSpecification.publicFilter(
                null, null, null, null, null, null, Sort.by(Sort.Direction.ASC, "endTime")
        );
        spec.toPredicate(m.root, m.query, m.cb);

        verify(m.statusPath).in(List.of(AuctionStatus.ACTIVE, AuctionStatus.SCHEDULED));
        verify(m.cb).equal(m.statusPath, AuctionStatus.ACTIVE);
        verify(caseExpr).when(any(Expression.class), eq(Integer.valueOf(0)));
        verify(caseExpr).otherwise(Integer.valueOf(1));
        verify(m.query).orderBy(List.of(priorityOrder, endTimeOrder));
    }

    @Test
    @DisplayName("publicFilter: không áp dụng ORDER BY trên count query (Long.class)")
    void publicFilter_PrioritizeActiveFirst_SkipsOrderByOnCountQuery() {
        CriteriaMocks m = setupCriteria(Long.class);

        Specification<Auction> spec = AuctionSpecification.publicFilter(
                null, null, null, null, null, null, Sort.by(Sort.Direction.ASC, "endTime")
        );
        spec.toPredicate(m.root, m.query, m.cb);

        verify(m.statusPath).in(List.of(AuctionStatus.ACTIVE, AuctionStatus.SCHEDULED));
        verify(m.query, never()).orderBy(anyList());
    }

    @Test
    @DisplayName("mineFilter: không truyền status -> không ép lọc ACTIVE/SCHEDULED")
    void mineFilter_NoStatus_DoesNotRestrictToOpenStatuses() {
        CriteriaMocks m = setupCriteria(Auction.class);

        Specification<Auction> spec = AuctionSpecification.mineFilter(1L, null, null);
        spec.toPredicate(m.root, m.query, m.cb);

        verify(m.statusPath, never()).in(any(java.util.Collection.class));
        verify(m.cb, never()).equal(eq(m.statusPath), any());
    }

    @Test
    @DisplayName("publicFilter: từ khóa tìm kiếm khớp cả product.title lẫn product.customCategoryName (null-safe)")
    @SuppressWarnings("unchecked")
    void publicFilter_Keyword_MatchesTitleOrCustomCategoryName() {
        CriteriaMocks m = setupCriteria(Auction.class);
        Expression<String> lowerTitle = mock(Expression.class);
        Expression<String> lowerCustom = mock(Expression.class);
        Predicate titleLike = mock(Predicate.class);
        Predicate customNotNull = mock(Predicate.class);
        Predicate customLike = mock(Predicate.class);
        Predicate customAnd = mock(Predicate.class);
        Predicate combinedOr = mock(Predicate.class);

        when(m.cb.lower(m.productTitlePath)).thenReturn(lowerTitle);
        when(m.cb.lower(m.productCustomCategoryPath)).thenReturn(lowerCustom);
        when(m.cb.like(lowerTitle, "%nhạc cụ%", '\\')).thenReturn(titleLike);
        when(m.cb.isNotNull(m.productCustomCategoryPath)).thenReturn(customNotNull);
        when(m.cb.like(lowerCustom, "%nhạc cụ%", '\\')).thenReturn(customLike);
        when(m.cb.and(customNotNull, customLike)).thenReturn(customAnd);
        when(m.cb.or(titleLike, customAnd)).thenReturn(combinedOr);

        Specification<Auction> spec = AuctionSpecification.publicFilter(
                "Nhạc cụ", null, null, null, null, null, null
        );
        spec.toPredicate(m.root, m.query, m.cb);

        verify(m.cb).like(lowerTitle, "%nhạc cụ%", '\\');
        verify(m.cb).isNotNull(m.productCustomCategoryPath);
        verify(m.cb).like(lowerCustom, "%nhạc cụ%", '\\');
        verify(m.cb).or(titleLike, customAnd);
    }

    @Test
    @DisplayName("publicFilter: lọc theo categoryId khớp cả chính danh mục đó lẫn mọi danh mục con (parent.id = categoryId)")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void publicFilter_CategoryId_MatchesSelfOrChildCategories() {
        Root<Auction> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Subquery<Long> productSubquery = mock(Subquery.class);
        Subquery<Long> childCategorySubquery = mock(Subquery.class);
        Root<Product> productRoot = mock(Root.class);
        Root<Category> categoryRoot = mock(Root.class);

        Path<Object> statusPath = mock(Path.class);
        Path<Object> productIdPath = mock(Path.class);
        Path<Object> productEntityIdPath = mock(Path.class);
        Path<Object> productStatusPath = mock(Path.class);
        Path<Object> productCategoryIdPath = mock(Path.class);
        Path<Long> categoryIdPath = mock(Path.class);
        Path<Object> categoryParentPath = mock(Path.class);
        Path<Object> categoryParentIdPath = mock(Path.class);

        Predicate directMatch = mock(Predicate.class);
        Predicate childMatch = mock(Predicate.class);
        Predicate parentIdEquals = mock(Predicate.class);
        Predicate combinedOr = mock(Predicate.class);

        when(query.getResultType()).thenReturn((Class) Auction.class);
        when(query.subquery(Long.class)).thenReturn(productSubquery, childCategorySubquery);
        when(productSubquery.from(Product.class)).thenReturn(productRoot);
        when(childCategorySubquery.from(Category.class)).thenReturn(categoryRoot);

        when(root.get("status")).thenReturn(statusPath);
        when(root.get("productId")).thenReturn(productIdPath);
        when(productRoot.get("id")).thenReturn(productEntityIdPath);
        when(productRoot.get("status")).thenReturn(productStatusPath);
        when(productRoot.get("categoryId")).thenReturn(productCategoryIdPath);
        when(categoryRoot.<Long>get("id")).thenReturn(categoryIdPath);
        when(categoryRoot.get("parent")).thenReturn(categoryParentPath);
        when(categoryParentPath.get("id")).thenReturn(categoryParentIdPath);

        when(statusPath.in(any(java.util.Collection.class))).thenReturn(mock(Predicate.class));
        when(productIdPath.in(any(Expression.class))).thenReturn(mock(Predicate.class));
        when(cb.notEqual(any(Expression.class), any(Object.class))).thenReturn(mock(Predicate.class));
        when(cb.equal(categoryParentIdPath, 10L)).thenReturn(parentIdEquals);
        when(cb.equal(productCategoryIdPath, 10L)).thenReturn(directMatch);
        when(productCategoryIdPath.in(childCategorySubquery)).thenReturn(childMatch);
        when(cb.or(directMatch, childMatch)).thenReturn(combinedOr);
        when(cb.and(any(Predicate[].class))).thenReturn(mock(Predicate.class));

        Specification<Auction> spec = AuctionSpecification.publicFilter(
                null, 10L, null, null, null, null, null
        );
        spec.toPredicate(root, query, cb);

        verify(childCategorySubquery).select(categoryIdPath);
        verify(childCategorySubquery).where(parentIdEquals);
        verify(cb).equal(productCategoryIdPath, 10L);
        verify(productCategoryIdPath).in(childCategorySubquery);
        verify(cb).or(directMatch, childMatch);
    }

    @Test
    @DisplayName("publicFilter: sort sellerRating,desc dùng correlated subquery Shop.weightedScore DESC rồi endTime ASC")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void publicFilter_SellerRatingDesc_OrdersByShopWeightedScoreSubquery() {
        CriteriaMocks m = setupCriteria(Auction.class);
        Subquery<BigDecimal> shopSubquery = mock(Subquery.class);
        Root<Shop> shopRoot = mock(Root.class);
        Path<BigDecimal> weightedScorePath = mock(Path.class);
        Path<Object> ownerIdPath = mock(Path.class);
        Expression<BigDecimal> coalescedScore = mock(Expression.class);
        Order scoreDesc = mock(Order.class);
        Order endTimeAsc = mock(Order.class);

        when(m.query.subquery(BigDecimal.class)).thenReturn(shopSubquery);
        when(shopSubquery.from(Shop.class)).thenReturn(shopRoot);
        when(shopRoot.<BigDecimal>get("weightedScore")).thenReturn(weightedScorePath);
        when(shopRoot.get("ownerId")).thenReturn(ownerIdPath);
        when(m.cb.coalesce(shopSubquery, BigDecimal.ZERO)).thenReturn(coalescedScore);
        when(m.cb.desc(coalescedScore)).thenReturn(scoreDesc);
        when(m.cb.asc(m.endTimePath)).thenReturn(endTimeAsc);

        Specification<Auction> spec = AuctionSpecification.publicFilter(
                null, null, null, null, null, null, null, Sort.by(Sort.Direction.DESC, "sellerRating")
        );
        spec.toPredicate(m.root, m.query, m.cb);

        verify(shopSubquery).select(weightedScorePath);
        verify(m.cb).coalesce(shopSubquery, BigDecimal.ZERO);
        verify(m.query).orderBy(List.of(scoreDesc, endTimeAsc));
    }

    private record CriteriaMocks(
            Root<Auction> root,
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            Path<Object> statusPath,
            Path<Object> endTimePath,
            Path<String> productTitlePath,
            Path<String> productCustomCategoryPath
    ) {}
}
