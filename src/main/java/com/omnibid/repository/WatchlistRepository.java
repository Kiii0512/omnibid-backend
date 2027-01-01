package com.omnibid.repository;

import com.omnibid.entity.Auction;
import com.omnibid.entity.Watchlist;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface WatchlistRepository extends JpaRepository<Watchlist, Long> {

    Optional<Watchlist> findByUserIdAndAuctionId(Long userId, Long auctionId);

    boolean existsByUserIdAndAuctionId(Long userId, Long auctionId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Watchlist w WHERE w.userId = :userId AND w.auctionId = :auctionId")
    int deleteByUserIdAndAuctionId(@Param("userId") Long userId, @Param("auctionId") Long auctionId);

    @Query("SELECT w.auctionId FROM Watchlist w WHERE w.userId = :userId AND w.auctionId IN :auctionIds")
    Set<Long> findWatchedAuctionIds(@Param("userId") Long userId,
                                    @Param("auctionIds") Collection<Long> auctionIds);

    List<Watchlist> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    @Query("SELECT DISTINCT w.userId FROM Watchlist w WHERE w.auctionId = :auctionId")
    List<Long> findDistinctUserIdsByAuctionId(@Param("auctionId") Long auctionId);

    @Query("""
        SELECT a FROM Watchlist w
        JOIN Auction a ON w.auctionId = a.id
        JOIN Product p ON a.productId = p.id
        WHERE w.userId = :userId
          AND p.status <> com.omnibid.enums.ProductStatus.HIDDEN
        ORDER BY CASE
            WHEN a.status = com.omnibid.enums.AuctionStatus.ACTIVE THEN 0
            WHEN a.status = com.omnibid.enums.AuctionStatus.SCHEDULED THEN 1
            ELSE 2
        END ASC, w.createdAt DESC
    """)
    Page<Auction> findWatchedAuctionsPrioritized(@Param("userId") Long userId, Pageable pageable);
}
