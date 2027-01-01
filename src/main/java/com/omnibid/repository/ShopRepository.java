package com.omnibid.repository;

import com.omnibid.entity.Shop;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ShopRepository extends JpaRepository<Shop, Long> {

    Optional<Shop> findByOwnerId(Long ownerId);

    Optional<Shop> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, Long id);

    List<Shop> findByOwnerIdIn(Collection<Long> ownerIds);

    @Query("""
        SELECT s FROM Shop s
        JOIN User u ON s.ownerId = u.id
        WHERE s.isActive = true
          AND u.status <> com.omnibid.enums.UserStatus.BANNED
          AND (:keyword IS NULL
               OR LOWER(s.shopName) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\'
               OR LOWER(s.slug) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\')
    """)
    Page<Shop> findPublicShops(@Param("keyword") String keyword, Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Shop s SET s.completedOrdersCount = s.completedOrdersCount + 1 WHERE s.ownerId = :ownerId")
    int incrementCompletedOrdersCount(@Param("ownerId") Long ownerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Shop s SET s.ratingAvg = :avg, s.ratingCount = :count, s.weightedScore = :weighted WHERE s.ownerId = :ownerId")
    int updateRatingStats(@Param("ownerId") Long ownerId,
                          @Param("avg") BigDecimal avg,
                          @Param("count") int count,
                          @Param("weighted") BigDecimal weighted);
}
