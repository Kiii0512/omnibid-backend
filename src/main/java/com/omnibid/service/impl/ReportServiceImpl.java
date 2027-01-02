package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.common.PageResponse;
import com.omnibid.common.SortWhitelist;
import com.omnibid.dto.report.AdminReportDetailResponse;
import com.omnibid.dto.report.AdminReportItemResponse;
import com.omnibid.dto.report.ReportRequest;
import com.omnibid.dto.report.ReportResolveRequest;
import com.omnibid.dto.report.ReportResponse;
import com.omnibid.dto.user.UserRef;
import com.omnibid.entity.Report;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.ReportDecision;
import com.omnibid.enums.ReportResolveAction;
import com.omnibid.enums.ReportStatus;
import com.omnibid.enums.ReportTargetType;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.NotificationService;
import com.omnibid.service.ReportService;
import com.omnibid.service.admin.AdminAuditService;
import com.omnibid.service.admin.AdminProductService;
import com.omnibid.service.admin.AdminReviewService;
import com.omnibid.service.admin.AdminShopService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class ReportServiceImpl implements ReportService {

    private static final Set<String> ALLOWED_SORT_PROPERTIES = Set.of("createdAt", "id", "status", "resolvedAt");

    private final ReportRepository reportRepository;
    private final ReportTargetResolver targetResolver;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final AdminAuditService adminAuditService;
    private final AdminReviewService adminReviewService;
    private final AdminShopService adminShopService;
    private final AdminProductService adminProductService;
    private final Clock clock;

    @Autowired
    public ReportServiceImpl(
            ReportRepository reportRepository,
            ReportTargetResolver targetResolver,
            UserRepository userRepository,
            NotificationService notificationService,
            AdminAuditService adminAuditService,
            AdminReviewService adminReviewService,
            AdminShopService adminShopService,
            AdminProductService adminProductService,
            Clock clock
    ) {
        this.reportRepository = reportRepository;
        this.targetResolver = targetResolver;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.adminAuditService = adminAuditService;
        this.adminReviewService = adminReviewService;
        this.adminShopService = adminShopService;
        this.adminProductService = adminProductService;
        this.clock = clock;
    }

    public ReportServiceImpl(
            ReportRepository reportRepository,
            OrderRepository orderRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            AuctionRepository auctionRepository,
            NotificationService notificationService,
            Clock clock
    ) {
        this(
                reportRepository,
                new ReportTargetResolver(orderRepository, productRepository, userRepository, auctionRepository, null, null),
                userRepository,
                notificationService,
                null,
                null,
                null,
                null,
                clock
        );
    }

    @Override
    @Transactional
    public ReportResponse createReport(CurrentUser currentUser, ReportRequest request) {
        if (request.reason() == null || request.reason().trim().isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Lý do báo cáo không được để trống");
        }
        String trimmedReason = request.reason().trim();
        if (trimmedReason.length() > 1000) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Lý do báo cáo tối đa 1000 ký tự");
        }

        targetResolver.validateCreateTargets(currentUser, request);

        Report report = Report.builder()
                .reporterId(currentUser.id())
                .reportedProductId(request.reportedProductId())
                .reportedUserId(request.reportedUserId())
                .reportedOrderId(request.reportedOrderId())
                .reportedShopId(request.reportedShopId())
                .reportedReviewId(request.reportedReviewId())
                .reason(trimmedReason)
                .status(ReportStatus.PENDING)
                .build();

        report = reportRepository.save(report);
        return new ReportResponse(report.getId(), report.getStatus(), report.getCreatedAt());
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminReportItemResponse> getAdminReports(
            CurrentUser admin,
            ReportStatus status,
            ReportTargetType targetType,
            Pageable pageable
    ) {
        requireAdmin(admin);
        SortWhitelist.validate(pageable, ALLOWED_SORT_PROPERTIES);
        Pageable effective = normalizePageable(pageable);

        String targetTypeStr = targetType != null ? targetType.name() : null;
        Page<Report> page = reportRepository.findAdminReports(status, targetTypeStr, effective);
        List<Report> reports = page.getContent();
        if (reports.isEmpty()) {
            return PageResponse.from(page, r -> null);
        }

        ReportTargetResolver.BatchTargetData batch = targetResolver.resolveBatch(reports);
        return PageResponse.from(page, r -> new AdminReportItemResponse(
                r.getId(),
                batch.reportersById().get(r.getReporterId()),
                batch.targetsByReportId().get(r.getId()),
                r.getReason(),
                r.getStatus(),
                r.getCreatedAt()
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public AdminReportDetailResponse getAdminReportById(CurrentUser admin, Long reportId) {
        requireAdmin(admin);
        Report report = reportRepository.findById(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy báo cáo #" + reportId));
        return toAdminReportDetail(report);
    }

    @Override
    @Transactional
    public AdminReportDetailResponse resolveReport(CurrentUser admin, Long reportId, ReportResolveRequest request) {
        requireAdmin(admin);

        if (request.decision() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Quyết định xử lý không được để trống");
        }
        if (request.note() == null || request.note().trim().isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Ghi chú xử lý không được để trống");
        }
        String note = request.note().trim();
        ReportResolveAction effectiveAction = request.action() != null ? request.action() : ReportResolveAction.NONE;

        if (request.decision() == ReportDecision.REJECTED && effectiveAction != ReportResolveAction.NONE) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Không thể áp dụng hành động xử lý khi bác bỏ báo cáo",
                    Map.of("fields", Map.of("action", "Chỉ hỗ trợ action khi decision = RESOLVED"))
            );
        }

        Report report = reportRepository.findByIdForUpdate(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy báo cáo #" + reportId));

        Instant now = Instant.now(clock);
        if (request.decision() == ReportDecision.RESOLVED) {
            report.resolve(note, admin.id(), now);
            executeQuickAction(admin, report, effectiveAction, note);
        } else {
            report.reject(note, admin.id(), now);
        }

        report = reportRepository.save(report);
        if (adminAuditService != null) {
            adminAuditService.record(
                    admin.id(),
                    "REPORT_RESOLVE",
                    "REPORT",
                    report.getId(),
                    "decision=" + request.decision() + ", action=" + effectiveAction + ", note=" + note
            );
        }
        log.info("Admin {} action=REPORT_{} target=REPORT:{} quickAction={} note={}",
                admin.id(), report.getStatus(), report.getId(), effectiveAction, note);

        notificationService.notify(
                report.getReporterId(),
                NotificationType.REPORT_RESOLVED,
                NotificationTemplates.reportResolvedTitle(report.getId(), report.getStatus()),
                NotificationTemplates.reportResolvedContent(report.getId(), note),
                "REPORT",
                report.getId()
        );

        return toAdminReportDetail(report);
    }

    private void executeQuickAction(
            CurrentUser admin,
            Report report,
            ReportResolveAction action,
            String note
    ) {
        if (action == ReportResolveAction.NONE) {
            return;
        }
        String actionReason = note.length() > 500 ? note.substring(0, 500) : note;
        switch (action) {
            case HIDE_REVIEW -> {
                if (report.getReportedReviewId() == null) {
                    throw invalidActionForTarget("Báo cáo này không gắn với đánh giá nào để ẩn");
                }
                requireActionReasonLength(actionReason);
                if (adminReviewService != null) {
                    adminReviewService.hideReview(admin, report.getReportedReviewId(), actionReason);
                }
            }
            case DEACTIVATE_SHOP -> {
                if (report.getReportedShopId() == null) {
                    throw invalidActionForTarget("Báo cáo này không gắn với gian hàng nào để vô hiệu hóa");
                }
                requireActionReasonLength(actionReason);
                if (adminShopService != null) {
                    adminShopService.deactivateShop(admin, report.getReportedShopId(), actionReason);
                }
            }
            case HIDE_PRODUCT -> {
                if (report.getReportedProductId() == null) {
                    throw invalidActionForTarget("Báo cáo này không gắn với sản phẩm nào để ẩn");
                }
                if (adminProductService != null) {
                    adminProductService.hideProduct(admin, report.getReportedProductId(), actionReason);
                }
            }
            case NONE -> { }
        }
    }

    private void requireActionReasonLength(String reason) {
        if (reason == null || reason.length() < 5) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Ghi chú xử lý phải có ít nhất 5 ký tự khi thực hiện hành động nhanh",
                    Map.of("fields", Map.of("note", "Ghi chú xử lý phải có ít nhất 5 ký tự khi kèm hành động nhanh"))
            );
        }
    }

    private BusinessException invalidActionForTarget(String message) {
        return new BusinessException(
                ErrorCode.VALIDATION_ERROR,
                message,
                Map.of("fields", Map.of("action", message))
        );
    }

    private void requireAdmin(CurrentUser user) {
        if (user == null || !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Yêu cầu quyền quản trị viên");
        }
    }

    private Pageable normalizePageable(Pageable pageable) {
        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.min(Math.max(1, pageable.getPageSize()), 100);
        Sort sort = pageable.getSort().isSorted()
                ? pageable.getSort()
                : Sort.by(Sort.Direction.DESC, "createdAt");
        return PageRequest.of(page, size, sort);
    }

    private AdminReportDetailResponse toAdminReportDetail(Report report) {
        return new AdminReportDetailResponse(
                report.getId(),
                loadUserRef(report.getReporterId()),
                targetResolver.resolveSingle(report),
                report.getReason(),
                report.getStatus(),
                report.getCreatedAt(),
                report.getAdminNote(),
                report.getResolvedBy() != null ? loadUserRef(report.getResolvedBy()) : null,
                report.getResolvedAt()
        );
    }

    private UserRef loadUserRef(Long userId) {
        if (userId == null) {
            return null;
        }
        return userRepository.findById(userId)
                .map(u -> new UserRef(u.getId(), u.getFullName()))
                .orElse(null);
    }
}
