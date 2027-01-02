package com.omnibid.repository;

import com.omnibid.entity.Review;
import com.omnibid.enums.ReviewRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReviewRepository extends JpaRepository<Review, Long> {

    Optional<Review> findByOrderIdAndReviewerId(Long orderId, Long reviewerId);

    boolean existsByOrderIdAndReviewerId(Long orderId, Long reviewerId);

    List<Review> findByOrderIdOrderByCreatedAtAsc(Long orderId);

    Page<Review> findByRevieweeIdAndReviewRoleAndIsHiddenFalse(
            Long revieweeId,
            ReviewRole reviewRole,
            Pageable pageable
    );

    @Query("""
        SELECT COUNT(r), COALESCE(AVG(r.rating), 0)
        FROM Review r
        WHERE r.revieweeId = :revieweeId
          AND r.reviewRole = :role
          AND r.isHidden = false
    """)
    List<Object[]> aggregateRatingStats(@Param("revieweeId") Long revieweeId,
                                        @Param("role") ReviewRole role);

    @Query("""
        SELECT r.rating, COUNT(r)
        FROM Review r
        WHERE r.revieweeId = :revieweeId
          AND r.reviewRole = :role
          AND r.isHidden = false
        GROUP BY r.rating
    """)
    List<Object[]> countRatingBreakdown(@Param("revieweeId") Long revieweeId,
                                        @Param("role") ReviewRole role);

    @Query("""
        SELECT r FROM Review r
        WHERE (:role IS NULL OR r.reviewRole = :role)
          AND (:isHidden IS NULL OR r.isHidden = :isHidden)
          AND (:rating IS NULL OR r.rating = :rating)
          AND (:orderId IS NULL OR r.orderId = :orderId)
          AND (:revieweeId IS NULL OR r.revieweeId = :revieweeId)
          AND (:keyword IS NULL
               OR (r.comment IS NOT NULL AND LOWER(r.comment) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\'))
    """)
    Page<Review> findAdminReviews(@Param("role") ReviewRole role,
                                  @Param("isHidden") Boolean isHidden,
                                  @Param("rating") Integer rating,
                                  @Param("orderId") Long orderId,
                                  @Param("revieweeId") Long revieweeId,
                                  @Param("keyword") String keyword,
                                  Pageable pageable);

    long countByIsHiddenTrue();

    long countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    @Query("""
        SELECT r FROM Review r
        WHERE (:from IS NULL OR r.createdAt >= :from)
          AND (:to IS NULL OR r.createdAt < :to)
          AND (:keyword IS NULL
               OR (r.comment IS NOT NULL AND LOWER(r.comment) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\'))
        ORDER BY r.createdAt DESC, r.id DESC
    """)
    List<Review> findForCsvExport(@Param("from") Instant from,
                                  @Param("to") Instant to,
                                  @Param("keyword") String keyword,
                                  Pageable pageable);
}
