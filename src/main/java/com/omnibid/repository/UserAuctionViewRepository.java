package com.omnibid.repository;

import com.omnibid.entity.UserAuctionView;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserAuctionViewRepository extends JpaRepository<UserAuctionView, Long> {

    Optional<UserAuctionView> findByUserIdAndAuctionId(Long userId, Long auctionId);

    List<UserAuctionView> findByUserIdOrderByLastViewedAtDesc(Long userId, Pageable pageable);

    @Query("SELECT DISTINCT v.userId FROM UserAuctionView v WHERE v.auctionId = :auctionId AND v.lastViewedAt >= :since")
    List<Long> findDistinctUserIdsByAuctionIdAndLastViewedAtGreaterThanEqual(
            @Param("auctionId") Long auctionId,
            @Param("since") Instant since
    );
}
