package com.omnibid.repository;

import com.omnibid.entity.Report;
import com.omnibid.enums.ReportStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReportRepository extends JpaRepository<Report, Long> {

    @Query(value = "SELECT * FROM reports WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Report> findByIdForUpdate(@Param("id") Long id);

    List<Report> findByReporterId(Long reporterId);

    List<Report> findByStatus(ReportStatus status);

    List<Report> findByReportedOrderId(Long reportedOrderId);

    boolean existsByReporterIdAndReportedOrderIdAndStatus(Long reporterId, Long reportedOrderId, ReportStatus status);

    boolean existsByReporterIdAndReportedUserIdAndStatus(Long reporterId, Long reportedUserId, ReportStatus status);

    boolean existsByReporterIdAndReportedProductIdAndStatus(Long reporterId, Long reportedProductId, ReportStatus status);

    boolean existsByReportedProductId(Long reportedProductId);

    @Query("""
        SELECT r FROM Report r
        WHERE (:status IS NULL OR r.status = :status)
          AND (
              :targetType IS NULL
              OR (:targetType = 'PRODUCT' AND r.reportedProductId IS NOT NULL)
              OR (:targetType = 'USER' AND r.reportedUserId IS NOT NULL)
              OR (:targetType = 'ORDER' AND r.reportedOrderId IS NOT NULL)
              OR (:targetType = 'SHOP' AND r.reportedShopId IS NOT NULL)
              OR (:targetType = 'REVIEW' AND r.reportedReviewId IS NOT NULL)
          )
    """)
    Page<Report> findAdminReports(@Param("status") ReportStatus status,
                                  @Param("targetType") String targetType,
                                  Pageable pageable);

    long countByStatus(ReportStatus status);

    @Query("""
        SELECT r FROM Report r
        WHERE (:from IS NULL OR r.createdAt >= :from)
          AND (:to IS NULL OR r.createdAt < :to)
          AND (:status IS NULL OR r.status = :status)
          AND (:keyword IS NULL OR LOWER(r.reason) LIKE LOWER(CONCAT('%', :keyword, '%')) ESCAPE '\\')
        ORDER BY r.createdAt DESC, r.id DESC
    """)
    List<Report> findForCsvExport(@Param("from") Instant from,
                                  @Param("to") Instant to,
                                  @Param("status") ReportStatus status,
                                  @Param("keyword") String keyword,
                                  Pageable pageable);
}
