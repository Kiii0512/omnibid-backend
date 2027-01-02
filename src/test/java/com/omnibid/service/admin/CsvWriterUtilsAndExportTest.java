package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.CsvWriterUtils;
import com.omnibid.common.CsvWriterUtils.Cell;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AdminAuditLogRepository;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.impl.AdminExportServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CsvWriterUtilsAndExportTest {

    private static final Instant NOW = Instant.parse("2026-07-12T10:00:00Z");

    @Mock private UserRepository userRepository;
    @Mock private AuctionRepository auctionRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ReportRepository reportRepository;
    @Mock private ShopRepository shopRepository;
    @Mock private ReviewRepository reviewRepository;
    @Mock private AdminAuditLogRepository adminAuditLogRepository;
    @Mock private AdminAuditService adminAuditService;

    private AdminExportServiceImpl exportService;
    private AppProperties appProperties;
    private final CurrentUser admin = new CurrentUser(99L, true);

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        exportService = new AdminExportServiceImpl(
                userRepository, auctionRepository, orderRepository, reportRepository,
                shopRepository, reviewRepository, adminAuditLogRepository, adminAuditService,
                appProperties, Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("CsvWriterUtils: UTF-8 BOM, escape RFC 4180 và chống CSV formula injection (=, +, -, @)")
    void csvWriterUtils_BomEscapingAndFormulaInjectionGuard() {
        byte[] bytes = CsvWriterUtils.writeCsv(
                List.of("id", "note", "formula1", "formula2", "formula3", "formula4"),
                List.of(List.of(
                        Cell.num(10L),
                        Cell.text("Có dấu \"phẩy\", và\nxuống dòng"),
                        Cell.text("=cmd|' /C calc'!A0"),
                        Cell.text("+1+2"),
                        Cell.text("-2+3"),
                        Cell.text("@SUM(1,2)")
                ))
        );

        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        assertThat(bytes[1]).isEqualTo((byte) 0xBB);
        assertThat(bytes[2]).isEqualTo((byte) 0xBF);

        String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertThat(csv).contains("\"Có dấu \"\"phẩy\"\", và\nxuống dòng\"");
        assertThat(csv).contains("'=cmd|' /C calc'!A0");
        assertThat(csv).contains("'+1+2");
        assertThat(csv).contains("'-2+3");
        assertThat(csv).contains("\"'@SUM(1,2)\"");
    }

    @Test
    @DisplayName("exportCsv(users): không lộ passwordHash/tokenVersion, đánh dấu truncated, ghi audit CSV_EXPORT và chặn resource lạ")
    void exportUsers_NoSecretsTruncatedFlagAuditAndInvalidResource() {
        appProperties.getAdmin().getExport().setMaxRows(1);

        User u1 = User.builder()
                .id(1L).fullName("=Evil Name").email("u1@omnibid.local").passwordHash("$2a$10$SECRET_HASH")
                .tokenVersion(7).phoneNumber("0901234567").role(UserRole.USER).status(UserStatus.ACTIVE)
                .emailVerifiedAt(NOW).warningCount(0).buyerRatingAvg(new BigDecimal("4.50")).buyerRatingCount(2)
                .createdAt(NOW).build();
        User u2 = User.builder()
                .id(2L).fullName("Second").email("u2@omnibid.local").role(UserRole.USER).status(UserStatus.ACTIVE).build();

        when(userRepository.findForCsvExport(any(), any(), any(), any(), any())).thenReturn(List.of(u1, u2));

        AdminExportService.CsvExportResult res = exportService.exportCsv(admin, "users", null, null, null, null);

        assertThat(res.filename()).isEqualTo("omnibid-users-20260712.csv");
        assertThat(res.truncated()).isTrue();
        assertThat(res.rowCount()).isEqualTo(1);

        String body = new String(res.content(), 3, res.content().length - 3, StandardCharsets.UTF_8);
        assertThat(body).startsWith("id,fullName,email,phoneNumber,role,status,emailVerified,warningCount,buyerRatingAvg,buyerRatingCount,createdAt");
        assertThat(body).contains("'=Evil Name");
        assertThat(body).doesNotContain("SECRET_HASH");
        assertThat(body).doesNotContain("passwordHash");
        assertThat(body).doesNotContain("tokenVersion");

        verify(adminAuditService).record(eq(99L), eq("CSV_EXPORT"), eq("USERS"), isNull(), contains("truncated=true"));

        assertThatThrownBy(() -> exportService.exportCsv(admin, "passwords", null, null, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
