package com.omnibid.repository.specification;

import com.omnibid.common.SearchKeywordUtils;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Category;
import com.omnibid.entity.Product;
import com.omnibid.entity.Shop;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.ProductStatus;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class AuctionSpecification {

    private static final List<AuctionStatus> DEFAULT_PUBLIC_STATUSES = List.of(
            AuctionStatus.ACTIVE,
            AuctionStatus.SCHEDULED
    );

    private AuctionSpecification() {}

    public static Specification<Auction> publicFilter(
            String keyword,
            Long categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            AuctionStatus status,
            Instant endBefore
    ) {
        return publicFilter(keyword, categoryId, minPrice, maxPrice, status, endBefore, null);
    }

    public static Specification<Auction> publicFilter(
            String keyword,
            Long categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            AuctionStatus status,
            Instant endBefore,
            Sort prioritizeActiveWithSort
    ) {
        return buildFilter(
                keyword, categoryId, minPrice, maxPrice, status, endBefore,
                null, true, true, prioritizeActiveWithSort, null
        );
    }

    public static Specification<Auction> publicFilter(
            String keyword,
            Long categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            AuctionStatus status,
            Instant endBefore,
            Sort prioritizeActiveWithSort,
            Sort customSort
    ) {
        return buildFilter(
                keyword, categoryId, minPrice, maxPrice, status, endBefore,
                null, true, true, prioritizeActiveWithSort, customSort
        );
    }

    public static Specification<Auction> publicFilterForSeller(
            Long sellerId,
            AuctionStatus status,
            Sort prioritizeActiveWithSort,
            Sort customSort
    ) {
        return buildFilter(
                null, null, null, null, status, null,
                sellerId, true, true, prioritizeActiveWithSort, customSort
        );
    }

    public static Specification<Auction> mineFilter(
            Long sellerId,
            AuctionStatus status,
            String keyword
    ) {
        return buildFilter(keyword, null, null, null, status, null, sellerId, false, false, null, null);
    }

    private static Specification<Auction> buildFilter(
            String keyword,
            Long categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            AuctionStatus status,
            Instant endBefore,
            Long sellerId,
            boolean excludeHiddenProducts,
            boolean defaultOpenStatuses,
            Sort prioritizeActiveWithSort,
            Sort customSort
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            } else if (defaultOpenStatuses) {
                predicates.add(root.get("status").in(DEFAULT_PUBLIC_STATUSES));
            }

            if (sellerId != null) {
                predicates.add(cb.equal(root.get("sellerId"), sellerId));
            }

            if (minPrice != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("currentPrice"), minPrice));
            }

            if (maxPrice != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("currentPrice"), maxPrice));
            }

            if (endBefore != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("endTime"), endBefore));
            }

            boolean hasKeyword = keyword != null && !keyword.isBlank();
            if (excludeHiddenProducts || hasKeyword || categoryId != null) {
                Subquery<Long> subquery = query.subquery(Long.class);
                Root<Product> productRoot = subquery.from(Product.class);
                subquery.select(productRoot.get("id"));

                List<Predicate> productPredicates = new ArrayList<>();
                if (excludeHiddenProducts) {
                    productPredicates.add(cb.notEqual(productRoot.get("status"), ProductStatus.HIDDEN));
                }
                if (hasKeyword) {
                    String escaped = SearchKeywordUtils.escapeLike(keyword);
                    if (escaped != null) {
                        String pattern = "%" + escaped.toLowerCase() + "%";
                        Predicate titleMatch = cb.like(cb.lower(productRoot.get("title")), pattern, '\\');
                        Predicate customCategoryMatch = cb.and(
                                cb.isNotNull(productRoot.get("customCategoryName")),
                                cb.like(cb.lower(productRoot.get("customCategoryName")), pattern, '\\')
                        );
                        productPredicates.add(cb.or(titleMatch, customCategoryMatch));
                    }
                }
                if (categoryId != null) {
                    Subquery<Long> childCategorySubquery = query.subquery(Long.class);
                    Root<Category> categoryRoot = childCategorySubquery.from(Category.class);
                    childCategorySubquery.select(categoryRoot.get("id"));
                    childCategorySubquery.where(cb.equal(categoryRoot.get("parent").get("id"), categoryId));
                    productPredicates.add(cb.or(
                            cb.equal(productRoot.get("categoryId"), categoryId),
                            productRoot.get("categoryId").in(childCategorySubquery)
                    ));
                }

                subquery.where(cb.and(productPredicates.toArray(new Predicate[0])));
                predicates.add(root.get("productId").in(subquery));
            }

            Sort effectiveCustomSort = prioritizeActiveWithSort != null ? prioritizeActiveWithSort : customSort;
            if (effectiveCustomSort != null
                    && effectiveCustomSort.isSorted()
                    && query != null
                    && query.getResultType() != Long.class
                    && query.getResultType() != long.class) {
                List<Order> orders = new ArrayList<>();
                if (prioritizeActiveWithSort != null) {
                    orders.add(cb.asc(
                            cb.<Integer>selectCase()
                                    .when(cb.equal(root.get("status"), AuctionStatus.ACTIVE), 0)
                                    .otherwise(1)
                    ));
                }
                for (Sort.Order sortOrder : effectiveCustomSort) {
                    if ("sellerRating".equals(sortOrder.getProperty())) {
                        Subquery<BigDecimal> shopScoreSubquery = query.subquery(BigDecimal.class);
                        Root<Shop> shopRoot = shopScoreSubquery.from(Shop.class);
                        shopScoreSubquery.select(shopRoot.get("weightedScore"));
                        shopScoreSubquery.where(cb.equal(shopRoot.get("ownerId"), root.get("sellerId")));
                        Expression<BigDecimal> scoreExpr = cb.coalesce(shopScoreSubquery, BigDecimal.ZERO);
                        orders.add(sortOrder.isAscending() ? cb.asc(scoreExpr) : cb.desc(scoreExpr));
                        orders.add(cb.asc(root.get("endTime")));
                    } else {
                        Path<?> path = root.get(sortOrder.getProperty());
                        orders.add(sortOrder.isAscending() ? cb.asc(path) : cb.desc(path));
                    }
                }
                query.orderBy(orders);
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
