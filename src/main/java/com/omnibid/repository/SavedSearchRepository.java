package com.omnibid.repository;

import com.omnibid.entity.SavedSearch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SavedSearchRepository extends JpaRepository<SavedSearch, Long> {

    long countByUserId(Long userId);

    Optional<SavedSearch> findByIdAndUserId(Long id, Long userId);

    @Query("""
        SELECT s FROM SavedSearch s
        WHERE s.userId = :userId
        ORDER BY CASE WHEN s.lastUsedAt IS NULL THEN 1 ELSE 0 END ASC,
                 s.lastUsedAt DESC,
                 s.createdAt DESC,
                 s.id DESC
    """)
    List<SavedSearch> findByUserIdOrdered(@Param("userId") Long userId);

    @Query("""
        SELECT s FROM SavedSearch s
        JOIN User u ON s.userId = u.id
        WHERE s.userId <> :sellerId
          AND u.status <> com.omnibid.enums.UserStatus.BANNED
          AND u.role <> com.omnibid.enums.UserRole.ADMIN
        ORDER BY s.id ASC
    """)
    List<SavedSearch> findActiveCandidatesExcludingSeller(@Param("sellerId") Long sellerId);
}
