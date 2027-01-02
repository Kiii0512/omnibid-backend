package com.omnibid.repository;

import com.omnibid.entity.AdminAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Long> {

    Page<AdminAuditLog> findByTargetTypeAndTargetIdOrderByCreatedAtDesc(
            String targetType,
            Long targetId,
            Pageable pageable
    );

    @Query("""
        SELECT a FROM AdminAuditLog a
        WHERE (:adminId IS NULL OR a.adminId = :adminId)
          AND (:action IS NULL OR a.action = :action)
          AND (:targetType IS NULL OR a.targetType = :targetType)
          AND (:targetId IS NULL OR a.targetId = :targetId)
          AND (:from IS NULL OR a.createdAt >= :from)
          AND (:to IS NULL OR a.createdAt < :to)
        ORDER BY a.createdAt DESC, a.id DESC
    """)
    Page<AdminAuditLog> searchAuditLogs(@Param("adminId") Long adminId,
                                        @Param("action") String action,
                                        @Param("targetType") String targetType,
                                        @Param("targetId") Long targetId,
                                        @Param("from") Instant from,
                                        @Param("to") Instant to,
                                        Pageable pageable);

    @Query("""
        SELECT a FROM AdminAuditLog a
        WHERE (:from IS NULL OR a.createdAt >= :from)
          AND (:to IS NULL OR a.createdAt < :to)
          AND (:keyword IS NULL
               OR LOWER(a.action) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\'
               OR LOWER(a.targetType) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\'
               OR (a.detail IS NOT NULL AND LOWER(a.detail) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\'))
        ORDER BY a.createdAt DESC, a.id DESC
    """)
    List<AdminAuditLog> findForCsvExport(@Param("from") Instant from,
                                         @Param("to") Instant to,
                                         @Param("keyword") String keyword,
                                         Pageable pageable);
}
