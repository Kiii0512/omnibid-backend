package com.omnibid.repository;

import com.omnibid.entity.UserStrike;
import com.omnibid.enums.StrikeReasonCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserStrikeRepository extends JpaRepository<UserStrike, Long> {

    List<UserStrike> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    Optional<UserStrike> findByIdAndUserId(Long id, Long userId);

    Optional<UserStrike> findByOrderIdAndReasonCode(Long orderId, StrikeReasonCode reasonCode);

    boolean existsByOrderIdAndReasonCode(Long orderId, StrikeReasonCode reasonCode);

    long countByUserIdAndRevokedAtIsNull(Long userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE UserStrike s
        SET s.revokedAt = :now, s.revokedBy = :adminId, s.revokeReason = :reason
        WHERE s.userId = :userId AND s.revokedAt IS NULL
    """)
    int revokeAllActiveByUserId(@Param("userId") Long userId,
                                @Param("adminId") Long adminId,
                                @Param("reason") String reason,
                                @Param("now") Instant now);
}
