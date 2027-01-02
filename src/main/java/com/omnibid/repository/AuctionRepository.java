package com.omnibid.repository;

import com.omnibid.entity.Auction;
import com.omnibid.enums.AuctionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface AuctionRepository extends JpaRepository<Auction, Long>, JpaSpecificationExecutor<Auction> {

    @Query(value = "SELECT * FROM auctions WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Auction> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT * FROM auctions WHERE id IN (:ids) ORDER BY id ASC FOR UPDATE", nativeQuery = true)
    List<Auction> findAllByIdInForUpdateOrderByIdAsc(@Param("ids") List<Long> ids);

    List<Auction> findByStatus(AuctionStatus status);

    Page<Auction> findByStatus(AuctionStatus status, Pageable pageable);

    List<Auction> findByStatusAndStartTimeLessThanEqual(AuctionStatus status, Instant now);

    List<Auction> findByStatusAndEndTimeLessThanEqual(AuctionStatus status, Instant now);

    @Query("SELECT a.id FROM Auction a WHERE a.status = :status AND a.startTime <= :now ORDER BY a.startTime ASC, a.id ASC")
    List<Long> findIdsByStatusAndStartTimeLessThanEqual(@Param("status") AuctionStatus status, @Param("now") Instant now, Pageable pageable);

    @Query("SELECT a.id FROM Auction a WHERE a.status = :status AND a.endTime <= :now ORDER BY a.endTime ASC, a.id ASC")
    List<Long> findIdsByStatusAndEndTimeLessThanEqual(@Param("status") AuctionStatus status, @Param("now") Instant now, Pageable pageable);

    Optional<Auction> findFirstByProductIdAndStatusIn(Long productId, Collection<AuctionStatus> statuses);

    List<Auction> findByProductIdAndStatusIn(Long productId, Collection<AuctionStatus> statuses);

    List<Auction> findByProductIdInAndStatusIn(Collection<Long> productIds, Collection<AuctionStatus> statuses);

    @Query("SELECT DISTINCT a.productId FROM Auction a WHERE a.productId IN :productIds")
    Set<Long> findProductIdsWithAnyAuction(@Param("productIds") Collection<Long> productIds);

    List<Auction> findBySellerIdAndStatusIn(Long sellerId, Collection<AuctionStatus> statuses);

    long countByStatus(AuctionStatus status);

    long countBySellerIdAndStatusIn(Long sellerId, Collection<AuctionStatus> statuses);

    boolean existsByProductId(Long productId);

    boolean existsByProductIdAndStatusIn(Long productId, Collection<AuctionStatus> statuses);

    Page<Auction> findBySellerId(Long sellerId, Pageable pageable);

    Page<Auction> findBySellerIdAndStatus(Long sellerId, AuctionStatus status, Pageable pageable);

    @Query("SELECT a.id FROM Auction a WHERE a.sellerId = :sellerId AND a.status IN :statuses ORDER BY a.id ASC")
    List<Long> findIdsBySellerIdAndStatusInOrderByIdAsc(@Param("sellerId") Long sellerId,
                                                        @Param("statuses") Collection<AuctionStatus> statuses);

    @Query("SELECT a.id FROM Auction a WHERE a.productId = :productId AND a.status IN :statuses ORDER BY a.id ASC")
    List<Long> findIdsByProductIdAndStatusInOrderByIdAsc(@Param("productId") Long productId,
                                                         @Param("statuses") Collection<AuctionStatus> statuses);

    @Query("""
        SELECT a FROM Auction a
        WHERE (:status IS NULL OR a.status = :status)
          AND (:sellerId IS NULL OR a.sellerId = :sellerId)
          AND (:keyword IS NULL OR EXISTS (
              SELECT 1 FROM Product p
              WHERE p.id = a.productId AND LOWER(p.title) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\'
          ))
    """)
    Page<Auction> findAdminAuctions(@Param("keyword") String keyword,
                                    @Param("status") AuctionStatus status,
                                    @Param("sellerId") Long sellerId,
                                    Pageable pageable);

    @Query("SELECT a.status, COUNT(a) FROM Auction a GROUP BY a.status")
    List<Object[]> countGroupedByStatus();

    @Query("SELECT COUNT(a) FROM Auction a JOIN Product p ON a.productId = p.id WHERE p.categoryId = :categoryId AND a.status = com.omnibid.enums.AuctionStatus.ACTIVE")
    long countActiveAuctionsByCategoryId(@Param("categoryId") Long categoryId);

    @Query("SELECT p.categoryId, COUNT(a) FROM Auction a JOIN Product p ON a.productId = p.id WHERE a.status = com.omnibid.enums.AuctionStatus.ACTIVE AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN GROUP BY p.categoryId")
    List<Object[]> countActiveAuctionsGroupedByCategory();

    @Query("""
        SELECT COUNT(a) FROM Auction a
        JOIN Product p ON a.productId = p.id
        JOIN Category c ON p.categoryId = c.id
        WHERE a.status = com.omnibid.enums.AuctionStatus.ACTIVE
          AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN
          AND (c.id = :categoryId OR c.parent.id = :categoryId)
    """)
    long countActiveAuctionsInSubtree(@Param("categoryId") Long categoryId);

    @Query("SELECT CASE WHEN COUNT(a) > 0 THEN true ELSE false END FROM Auction a JOIN Product p ON a.productId = p.id WHERE a.id = :auctionId AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN")
    boolean isPubliclyVisible(@Param("auctionId") Long auctionId);

    @Query("""
        SELECT a FROM Auction a
        JOIN Product p ON a.productId = p.id
        WHERE a.status = com.omnibid.enums.AuctionStatus.ACTIVE
          AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN
          AND (:excludeSellerId IS NULL OR a.sellerId <> :excludeSellerId)
        ORDER BY a.endTime ASC, a.id ASC
    """)
    List<Auction> findActiveRecommendationPool(@Param("excludeSellerId") Long excludeSellerId, Pageable pageable);

    @Query("""
        SELECT a.id FROM Auction a
        WHERE a.status = com.omnibid.enums.AuctionStatus.ACTIVE
          AND a.endingSoonNotifiedAt IS NULL
          AND a.endTime > :now
          AND a.endTime <= :cutoff
        ORDER BY a.endTime ASC, a.id ASC
    """)
    List<Long> findIdsPendingEndingSoonNotification(@Param("now") Instant now,
                                                    @Param("cutoff") Instant cutoff,
                                                    Pageable pageable);

    @Query("""
        SELECT a.id FROM Auction a
        JOIN Product p ON a.productId = p.id
        WHERE a.status = com.omnibid.enums.AuctionStatus.ACTIVE
          AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN
          AND a.leaderEndingSoonEmailSentAt IS NULL
          AND a.endTime > :now
          AND a.endTime <= :cutoff
        ORDER BY a.endTime ASC, a.id ASC
    """)
    List<Long> findIdsPendingLeaderEndingSoonEmail(@Param("now") Instant now,
                                                   @Param("cutoff") Instant cutoff,
                                                   Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE Auction a
        SET a.leaderEndingSoonEmailSentAt = :sentAt
        WHERE a.id = :id AND a.leaderEndingSoonEmailSentAt IS NULL
    """)
    int markLeaderEndingSoonEmailSentIfNull(@Param("id") Long id, @Param("sentAt") Instant sentAt);

    @Query("""
        SELECT a.sellerId, COUNT(a) FROM Auction a
        JOIN Product p ON a.productId = p.id
        WHERE a.sellerId IN :sellerIds
          AND a.status = com.omnibid.enums.AuctionStatus.ACTIVE
          AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN
        GROUP BY a.sellerId
    """)
    List<Object[]> countActiveAuctionsBySellerIds(@Param("sellerIds") Collection<Long> sellerIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Auction a SET a.watchCount = a.watchCount + 1 WHERE a.id = :id")
    int incrementWatchCount(@Param("id") Long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Auction a SET a.watchCount = CASE WHEN a.watchCount > 0 THEN a.watchCount - 1 ELSE 0 END WHERE a.id = :id")
    int decrementWatchCount(@Param("id") Long id);

    @Query("""
        SELECT a.id FROM Auction a
        JOIN Product p ON a.productId = p.id
        WHERE a.status = com.omnibid.enums.AuctionStatus.SCHEDULED
          AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN
          AND a.openingSoonNotifiedAt IS NULL
          AND a.startTime > :now
          AND a.startTime <= :cutoff
        ORDER BY a.startTime ASC, a.id ASC
    """)
    List<Long> findIdsPendingOpeningSoonNotification(@Param("now") Instant now,
                                                     @Param("cutoff") Instant cutoff,
                                                     Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE Auction a
        SET a.openingSoonNotifiedAt = :notifiedAt
        WHERE a.id = :id AND a.openingSoonNotifiedAt IS NULL
    """)
    int markOpeningSoonNotifiedIfNull(@Param("id") Long id, @Param("notifiedAt") Instant notifiedAt);

    @Query("""
        SELECT a.id FROM Auction a
        JOIN Product p ON a.productId = p.id
        WHERE a.status = com.omnibid.enums.AuctionStatus.ACTIVE
          AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN
          AND a.savedSearchNotifiedAt IS NULL
        ORDER BY a.startTime ASC, a.id ASC
    """)
    List<Long> findIdsPendingSavedSearchNotification(Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE Auction a
        SET a.savedSearchNotifiedAt = :notifiedAt
        WHERE a.id = :id AND a.savedSearchNotifiedAt IS NULL
    """)
    int markSavedSearchNotifiedIfNull(@Param("id") Long id, @Param("notifiedAt") Instant notifiedAt);

    List<Auction> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    @Query("SELECT a FROM Auction a ORDER BY a.createdAt DESC, a.id DESC")
    List<Auction> findRecentForAnomalyScan(Pageable pageable);

    @Query("""
        SELECT a.productId, COUNT(a)
        FROM Auction a
        WHERE a.productId IN :productIds
          AND a.status = com.omnibid.enums.AuctionStatus.CANCELLED
        GROUP BY a.productId
    """)
    List<Object[]> countCancelledByProductIds(@Param("productIds") Collection<Long> productIds);

    @Query("""
        SELECT a.sellerId, COUNT(a)
        FROM Auction a
        WHERE a.sellerId IN :sellerIds
          AND a.status = com.omnibid.enums.AuctionStatus.CANCELLED
          AND a.createdAt >= :since
        GROUP BY a.sellerId
    """)
    List<Object[]> countRecentCancelledBySellerIds(@Param("sellerIds") Collection<Long> sellerIds,
                                                   @Param("since") Instant since);

    @Query("""
        SELECT a FROM Auction a
        WHERE (:from IS NULL OR a.createdAt >= :from)
          AND (:to IS NULL OR a.createdAt < :to)
          AND (:status IS NULL OR a.status = :status)
        ORDER BY a.createdAt DESC, a.id DESC
    """)
    List<Auction> findForCsvExport(@Param("from") Instant from,
                                   @Param("to") Instant to,
                                   @Param("status") AuctionStatus status,
                                   Pageable pageable);
}
