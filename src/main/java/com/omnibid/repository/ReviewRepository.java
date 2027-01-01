package com.omnibid.repository;

import com.omnibid.entity.Review;
import com.omnibid.enums.ReviewRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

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
}
