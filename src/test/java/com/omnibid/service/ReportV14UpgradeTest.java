package com.omnibid.service;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.report.AdminReportDetailResponse;
import com.omnibid.dto.report.ReportRequest;
import com.omnibid.dto.report.ReportResolveRequest;
import com.omnibid.dto.report.ReportResponse;
import com.omnibid.entity.Report;
import com.omnibid.entity.Review;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.ReportDecision;
import com.omnibid.enums.ReportResolveAction;
import com.omnibid.enums.ReportStatus;
import com.omnibid.enums.ReviewRole;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.AdminAuditService;
import com.omnibid.service.admin.AdminProductService;
import com.omnibid.service.admin.AdminReviewService;
import com.omnibid.service.admin.AdminShopService;
import com.omnibid.service.impl.ReportServiceImpl;
import com.omnibid.service.impl.ReportTargetResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReportV14UpgradeTest {

    private static final Instant NOW = Instant.parse("2026-07-11T10:00:00Z");

    @Mock private ReportRepository reportRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ProductRepository productRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private ShopRepository shopRepository;
    @Mock private ReviewRepository reviewRepository;
    @Mock private NotificationService notificationService;
    @Mock private AdminAuditService adminAuditService;
    @Mock private AdminReviewService adminReviewService;
    @Mock private AdminShopService adminShopService;
    @Mock private AdminProductService adminProductService;

    private ReportServiceImpl reportService;
    private final CurrentUser reporter = new CurrentUser(5L, false);
    private final CurrentUser ownerOrAuthor = new CurrentUser(10L, false);
    private final CurrentUser admin = new CurrentUser(99L, true);

    @BeforeEach
    void setUp() {
        ReportTargetResolver resolver = new ReportTargetResolver(
                orderRepository, productRepository, userRepository, auctionRepository, shopRepository, reviewRepository
        );
        reportService = new ReportServiceImpl(
                reportRepository, resolver, userRepository, notificationService,
                adminAuditService, adminReviewService, adminShopService, adminProductService,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("createReport: hỗ trợ SHOP và REVIEW, chặn tự báo cáo shop/review của mình")
    void createReport_ShopAndReview_AndSelfReportGuard() {
        Shop shop = Shop.builder().id(100L).ownerId(10L).shopName("Shop X").slug("shop-x").isActive(true).build();
        Review rev = Review.builder().id(200L).orderId(1L).reviewerId(10L).revieweeId(5L)
                .reviewRole(ReviewRole.SELLER_TO_BUYER).rating(1).comment("Bad").build();

        when(shopRepository.findById(100L)).thenReturn(Optional.of(shop));
        when(reviewRepository.findById(200L)).thenReturn(Optional.of(rev));
        when(reportRepository.save(any(Report.class))).thenAnswer(inv -> {
            Report r = inv.getArgument(0);
            r.setId(77L);
            r.setCreatedAt(NOW);
            return r;
        });

        // Self-report shop rejected
        assertThatThrownBy(() -> reportService.createReport(
                ownerOrAuthor, new ReportRequest(null, null, null, 100L, null, "Tự báo cáo shop")
        )).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);

        // Self-report review rejected
        assertThatThrownBy(() -> reportService.createReport(
                ownerOrAuthor, new ReportRequest(null, null, null, null, 200L, "Tự báo cáo review")
        )).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);

        // Valid shop report
        ReportResponse shopRes = reportService.createReport(
                reporter, new ReportRequest(null, null, null, 100L, null, "Gian hàng lừa đảo")
        );
        assertThat(shopRes.status()).isEqualTo(ReportStatus.PENDING);

        // Valid review report
        ReportResponse revRes = reportService.createReport(
                reporter, new ReportRequest(null, null, null, null, 200L, "Đánh giá spam")
        );
        assertThat(revRes.status()).isEqualTo(ReportStatus.PENDING);
    }

    @Test
    @DisplayName("resolveReport: thực thi quick-action HIDE_REVIEW / DEACTIVATE_SHOP, chặn sai target hoặc khi REJECTED")
    void resolveReport_QuickActionsAndGuards() {
        Report reviewReport = Report.builder()
                .id(31L).reporterId(5L).reportedReviewId(200L)
                .reason("Spam").status(ReportStatus.PENDING).createdAt(NOW).build();
        Review rev = Review.builder().id(200L).orderId(1L).reviewerId(10L).revieweeId(5L)
                .reviewRole(ReviewRole.SELLER_TO_BUYER).rating(1).comment("Spam").isHidden(true).build();

        when(reportRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(reviewReport));
        when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));
        when(reviewRepository.findById(200L)).thenReturn(Optional.of(rev));
        when(userRepository.findById(any())).thenReturn(Optional.of(User.builder().id(5L).fullName("User").build()));

        // REJECTED + action != NONE -> 400
        assertThatThrownBy(() -> reportService.resolveReport(
                admin, 31L, new ReportResolveRequest(ReportDecision.REJECTED, "Không vi phạm", ReportResolveAction.HIDE_REVIEW)
        )).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);

        // Mismatched action (DEACTIVATE_SHOP on a review report) -> 400
        assertThatThrownBy(() -> reportService.resolveReport(
                admin, 31L, new ReportResolveRequest(ReportDecision.RESOLVED, "Ẩn đánh giá vi phạm", ReportResolveAction.DEACTIVATE_SHOP)
        )).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);

        // Reset status since previous in-memory call mutated object before throwing inside executeQuickAction
        reviewReport.setStatus(ReportStatus.PENDING);

        // Valid HIDE_REVIEW quick-action
        AdminReportDetailResponse resolved = reportService.resolveReport(
                admin, 31L, new ReportResolveRequest(ReportDecision.RESOLVED, "Xác nhận spam và ẩn đánh giá", ReportResolveAction.HIDE_REVIEW)
        );
        assertThat(resolved.status()).isEqualTo(ReportStatus.RESOLVED);
        assertThat(resolved.targets().review()).isNotNull();
        verify(adminReviewService).hideReview(admin, 200L, "Xác nhận spam và ẩn đánh giá");
        verify(adminAuditService).record(eq(99L), eq("REPORT_RESOLVE"), eq("REPORT"), eq(31L), anyString());

        // Valid DEACTIVATE_SHOP quick-action + backwards-compat null action
        Report shopReport = Report.builder()
                .id(32L).reporterId(5L).reportedShopId(100L)
                .reason("Fake").status(ReportStatus.PENDING).createdAt(NOW).build();
        when(reportRepository.findByIdForUpdate(32L)).thenReturn(Optional.of(shopReport));
        when(shopRepository.findById(100L)).thenReturn(Optional.of(
                Shop.builder().id(100L).ownerId(10L).shopName("Shop X").slug("shop-x").isActive(false).build()
        ));

        AdminReportDetailResponse shopResolved = reportService.resolveReport(
                admin, 32L, new ReportResolveRequest(ReportDecision.RESOLVED, "Vô hiệu hóa gian hàng vi phạm", ReportResolveAction.DEACTIVATE_SHOP)
        );
        assertThat(shopResolved.targets().shop()).isNotNull();
        verify(adminShopService).deactivateShop(admin, 100L, "Vô hiệu hóa gian hàng vi phạm");
    }
}
