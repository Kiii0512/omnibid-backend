package com.omnibid.repository;

import com.omnibid.entity.AutoBid;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AutoBidRepository extends JpaRepository<AutoBid, Long> {

    Optional<AutoBid> findByAuctionIdAndUserId(Long auctionId, Long userId);

    @Query("""
        SELECT ab FROM AutoBid ab
        WHERE ab.auctionId = :auctionId
          AND ab.status = com.omnibid.enums.AutoBidStatus.ACTIVE
          AND ab.userId <> :excludeUserId
        ORDER BY ab.maxAmount DESC, ab.createdAt ASC, ab.id ASC
    """)
    List<AutoBid> findActiveOpponentsOrdered(@Param("auctionId") Long auctionId,
                                             @Param("excludeUserId") Long excludeUserId);
}
