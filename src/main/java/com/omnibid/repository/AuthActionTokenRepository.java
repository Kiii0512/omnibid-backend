package com.omnibid.repository;

import com.omnibid.entity.AuthActionToken;
import com.omnibid.enums.AuthActionTokenType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface AuthActionTokenRepository extends JpaRepository<AuthActionToken, Long> {

    @Query(
            value = "SELECT * FROM auth_action_tokens "
                    + "WHERE user_id = :userId AND token_type = :tokenType "
                    + "AND used_at IS NULL AND revoked_at IS NULL "
                    + "ORDER BY id DESC LIMIT 1 FOR UPDATE",
            nativeQuery = true
    )
    Optional<AuthActionToken> findLatestActiveForUpdate(
            @Param("userId") Long userId,
            @Param("tokenType") String tokenType
    );

    Optional<AuthActionToken> findTopByUserIdAndTokenTypeOrderByIdDesc(Long userId, AuthActionTokenType tokenType);

    long countByUserIdAndTokenTypeAndCreatedAtAfter(Long userId, AuthActionTokenType tokenType, Instant since);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE AuthActionToken t SET t.revokedAt = :now "
            + "WHERE t.userId = :userId AND t.tokenType = :tokenType "
            + "AND t.usedAt IS NULL AND t.revokedAt IS NULL")
    int revokeAllActiveByUserIdAndTokenType(
            @Param("userId") Long userId,
            @Param("tokenType") AuthActionTokenType tokenType,
            @Param("now") Instant now
    );
}
