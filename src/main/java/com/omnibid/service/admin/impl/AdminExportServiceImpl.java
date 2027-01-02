package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.CsvWriterUtils;
import com.omnibid.common.CsvWriterUtils.Cell;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.config.DateTimeConfig;
import com.omnibid.entity.AdminAuditLog;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Report;
import com.omnibid.entity.Review;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ReportStatus;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AdminAuditLogRepository;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.AdminAuditService;
import com.omnibid.service.admin.AdminExportService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminExportServiceImpl implements AdminExportService {

    private static final DateTimeFormatter FILE_DATE_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd").withZone(DateTimeConfig.DISPLAY_ZONE);

    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final OrderRepository orderRepository;
    private final ReportRepository reportRepository;
    private final ShopRepository shopRepository;
    private final ReviewRepository reviewRepository;
    private final AdminAuditLogRepository adminAuditLogRepository;
    private final AdminAuditService adminAuditService;
    private final AppProperties appProperties;
    private final Clock clock;

    @Override
    public CsvExportResult exportCsv(
            CurrentUser admin,
            String resource,
            LocalDate from,
            LocalDate to,
            String status,
            String keyword
    ) {
        AdminServiceSupport.requireAdmin(admin);
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Ngày bắt đầu không được lớn hơn ngày kết thúc",
                    Map.of("fields", Map.of("from", "Ngày bắt đầu phải nhỏ hơn hoặc bằng ngày kết thúc"))
            );
        }

        String normalized = resource != null ? resource.trim().toLowerCase(Locale.ROOT) : "";
        Instant fromInstant = from != null ? from.atStartOfDay(DateTimeConfig.DISPLAY_ZONE).toInstant() : null;
        Instant toInstant = to != null ? to.plusDays(1).atStartOfDay(DateTimeConfig.DISPLAY_ZONE).toInstant() : null;
        String escapedKeyword = AdminServiceSupport.normalizeKeyword(keyword);
        int maxRows = Math.max(1, appProperties.getAdmin().getExport().getMaxRows());
        PageRequest limitPlusOne = PageRequest.of(0, maxRows + 1);

        ExportData data = switch (normalized) {
            case "users" -> exportUsers(fromInstant, toInstant, status, escapedKeyword, limitPlusOne, maxRows);
            case "auctions" -> exportAuctions(fromInstant, toInstant, status, limitPlusOne, maxRows);
            case "orders" -> exportOrders(fromInstant, toInstant, status, limitPlusOne, maxRows);
            case "reports" -> exportReports(fromInstant, toInstant, status, escapedKeyword, limitPlusOne, maxRows);
            case "shops" -> exportShops(fromInstant, toInstant, escapedKeyword, limitPlusOne, maxRows);
            case "reviews" -> exportReviews(fromInstant, toInstant, escapedKeyword, limitPlusOne, maxRows);
            case "audit-logs" -> exportAuditLogs(fromInstant, toInstant, escapedKeyword, limitPlusOne, maxRows);
            default -> throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Tài nguyên xuất CSV không được hỗ trợ: " + resource,
                    Map.of("fields", Map.of("resource", "Hỗ trợ: users, auctions, orders, reports, shops, reviews, audit-logs"))
            );
        };

        byte[] bytes = CsvWriterUtils.writeCsv(data.headers(), data.rows());
        String datePart = FILE_DATE_FMT.format(Instant.now(clock));
        String filename = "omnibid-" + normalized + "-" + datePart + ".csv";

        String detail = "rows=" + data.rows().size() + ", truncated=" + data.truncated()
                + (from != null ? ", from=" + from : "")
                + (to != null ? ", to=" + to : "");
        adminAuditService.record(admin.id(), "CSV_EXPORT", normalized.toUpperCase(Locale.ROOT), null, detail);

        return new CsvExportResult(filename, bytes, data.rows().size(), data.truncated());
    }

    private ExportData exportUsers(
            Instant from, Instant to, String status, String keyword, PageRequest pageReq, int maxRows
    ) {
        UserStatus parsed = parseEnum(UserStatus.class, status, "status");
        List<User> fetched = userRepository.findForCsvExport(from, to, parsed, keyword, pageReq);
        boolean truncated = fetched.size() > maxRows;
        List<User> slice = truncated ? fetched.subList(0, maxRows) : fetched;

        List<String> headers = List.of(
                "id", "fullName", "email", "phoneNumber", "role", "status",
                "emailVerified", "warningCount", "buyerRatingAvg", "buyerRatingCount", "createdAt"
        );
        List<List<Cell>> rows = new ArrayList<>(slice.size());
        for (User u : slice) {
            rows.add(List.of(
                    Cell.num(u.getId()), Cell.text(u.getFullName()), Cell.text(u.getEmail()),
                    Cell.text(u.getPhoneNumber()), Cell.text(u.getRole() != null ? u.getRole().name() : ""),
                    Cell.text(u.getStatus() != null ? u.getStatus().name() : ""),
                    Cell.bool(u.isEmailVerified()), Cell.num(u.getWarningCount()),
                    Cell.num(u.getBuyerRatingAvg()), Cell.num(u.getBuyerRatingCount()), Cell.time(u.getCreatedAt())
            ));
        }
        return new ExportData(headers, rows, truncated);
    }

    private ExportData exportAuctions(Instant from, Instant to, String status, PageRequest pageReq, int maxRows) {
        AuctionStatus parsed = parseEnum(AuctionStatus.class, status, "status");
        List<Auction> fetched = auctionRepository.findForCsvExport(from, to, parsed, pageReq);
        boolean truncated = fetched.size() > maxRows;
        List<Auction> slice = truncated ? fetched.subList(0, maxRows) : fetched;

        List<String> headers = List.of(
                "id", "productId", "sellerId", "status", "startPrice", "currentPrice",
                "bidIncrement", "bidCount", "extensionCount", "startTime", "endTime",
                "winnerId", "finalPrice", "createdAt"
        );
        List<List<Cell>> rows = slice.stream().map(a -> List.of(
                Cell.num(a.getId()), Cell.num(a.getProductId()), Cell.num(a.getSellerId()),
                Cell.text(a.getStatus() != null ? a.getStatus().name() : ""),
                Cell.num(a.getStartPrice()), Cell.num(a.getCurrentPrice()), Cell.num(a.getBidIncrement()),
                Cell.num(a.getBidCount()), Cell.num(a.getExtensionCount()),
                Cell.time(a.getStartTime()), Cell.time(a.getEndTime()),
                Cell.num(a.getWinnerId()), Cell.num(a.getFinalPrice()), Cell.time(a.getCreatedAt())
        )).toList();
        return new ExportData(headers, rows, truncated);
    }

    private ExportData exportOrders(Instant from, Instant to, String status, PageRequest pageReq, int maxRows) {
        OrderStatus parsed = parseEnum(OrderStatus.class, status, "status");
        List<Order> fetched = orderRepository.findForCsvExport(from, to, parsed, pageReq);
        boolean truncated = fetched.size() > maxRows;
        List<Order> slice = truncated ? fetched.subList(0, maxRows) : fetched;

        List<String> headers = List.of(
                "id", "auctionId", "productId", "buyerId", "sellerId", "finalPrice",
                "status", "trackingCode", "paidAt", "shippedAt", "completedAt", "cancelledAt", "createdAt"
        );
        List<List<Cell>> rows = slice.stream().map(o -> List.of(
                Cell.num(o.getId()), Cell.num(o.getAuctionId()), Cell.num(o.getProductId()),
                Cell.num(o.getBuyerId()), Cell.num(o.getSellerId()), Cell.num(o.getFinalPrice()),
                Cell.text(o.getStatus() != null ? o.getStatus().name() : ""), Cell.text(o.getTrackingCode()),
                Cell.time(o.getPaidAt()), Cell.time(o.getShippedAt()), Cell.time(o.getCompletedAt()),
                Cell.time(o.getCancelledAt()), Cell.time(o.getCreatedAt())
        )).toList();
        return new ExportData(headers, rows, truncated);
    }

    private ExportData exportReports(
            Instant from, Instant to, String status, String keyword, PageRequest pageReq, int maxRows
    ) {
        ReportStatus parsed = parseEnum(ReportStatus.class, status, "status");
        List<Report> fetched = reportRepository.findForCsvExport(from, to, parsed, keyword, pageReq);
        boolean truncated = fetched.size() > maxRows;
        List<Report> slice = truncated ? fetched.subList(0, maxRows) : fetched;

        List<String> headers = List.of(
                "id", "reporterId", "reportedUserId", "reportedProductId", "reportedOrderId",
                "reportedShopId", "reportedReviewId", "status", "reason", "adminNote",
                "resolvedBy", "resolvedAt", "createdAt"
        );
        List<List<Cell>> rows = slice.stream().map(r -> List.of(
                Cell.num(r.getId()), Cell.num(r.getReporterId()), Cell.num(r.getReportedUserId()),
                Cell.num(r.getReportedProductId()), Cell.num(r.getReportedOrderId()),
                Cell.num(r.getReportedShopId()), Cell.num(r.getReportedReviewId()),
                Cell.text(r.getStatus() != null ? r.getStatus().name() : ""),
                Cell.text(r.getReason()), Cell.text(r.getAdminNote()),
                Cell.num(r.getResolvedBy()), Cell.time(r.getResolvedAt()), Cell.time(r.getCreatedAt())
        )).toList();
        return new ExportData(headers, rows, truncated);
    }

    private ExportData exportShops(Instant from, Instant to, String keyword, PageRequest pageReq, int maxRows) {
        List<Shop> fetched = shopRepository.findForCsvExport(from, to, keyword, pageReq);
        boolean truncated = fetched.size() > maxRows;
        List<Shop> slice = truncated ? fetched.subList(0, maxRows) : fetched;

        List<String> headers = List.of(
                "id", "ownerId", "shopName", "slug", "ratingAvg", "ratingCount",
                "weightedScore", "completedOrdersCount", "isActive", "deactivatedReason",
                "deactivatedAt", "createdAt"
        );
        List<List<Cell>> rows = slice.stream().map(s -> List.of(
                Cell.num(s.getId()), Cell.num(s.getOwnerId()), Cell.text(s.getShopName()), Cell.text(s.getSlug()),
                Cell.num(s.getRatingAvg()), Cell.num(s.getRatingCount()), Cell.num(s.getWeightedScore()),
                Cell.num(s.getCompletedOrdersCount()), Cell.bool(s.isActive()),
                Cell.text(s.getDeactivatedReason()), Cell.time(s.getDeactivatedAt()), Cell.time(s.getCreatedAt())
        )).toList();
        return new ExportData(headers, rows, truncated);
    }

    private ExportData exportReviews(Instant from, Instant to, String keyword, PageRequest pageReq, int maxRows) {
        List<Review> fetched = reviewRepository.findForCsvExport(from, to, keyword, pageReq);
        boolean truncated = fetched.size() > maxRows;
        List<Review> slice = truncated ? fetched.subList(0, maxRows) : fetched;

        List<String> headers = List.of(
                "id", "orderId", "reviewerId", "revieweeId", "reviewRole", "rating",
                "comment", "isHidden", "hiddenReason", "editedAt", "createdAt"
        );
        List<List<Cell>> rows = slice.stream().map(r -> List.of(
                Cell.num(r.getId()), Cell.num(r.getOrderId()), Cell.num(r.getReviewerId()), Cell.num(r.getRevieweeId()),
                Cell.text(r.getReviewRole() != null ? r.getReviewRole().name() : ""), Cell.num(r.getRating()),
                Cell.text(r.getComment()), Cell.bool(r.isHidden()), Cell.text(r.getHiddenReason()),
                Cell.time(r.getEditedAt()), Cell.time(r.getCreatedAt())
        )).toList();
        return new ExportData(headers, rows, truncated);
    }

    private ExportData exportAuditLogs(Instant from, Instant to, String keyword, PageRequest pageReq, int maxRows) {
        List<AdminAuditLog> fetched = adminAuditLogRepository.findForCsvExport(from, to, keyword, pageReq);
        boolean truncated = fetched.size() > maxRows;
        List<AdminAuditLog> slice = truncated ? fetched.subList(0, maxRows) : fetched;

        Set<Long> adminIds = slice.stream().map(AdminAuditLog::getAdminId).collect(Collectors.toSet());
        Map<Long, User> admins = adminIds.isEmpty()
                ? Collections.emptyMap()
                : userRepository.findAllById(adminIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        List<String> headers = List.of("id", "adminId", "adminEmail", "action", "targetType", "targetId", "detail", "createdAt");
        List<List<Cell>> rows = slice.stream().map(a -> {
            User actor = admins.get(a.getAdminId());
            return List.of(
                    Cell.num(a.getId()), Cell.num(a.getAdminId()),
                    Cell.text(actor != null ? actor.getEmail() : ""),
                    Cell.text(a.getAction()), Cell.text(a.getTargetType()),
                    Cell.num(a.getTargetId()), Cell.text(a.getDetail()), Cell.time(a.getCreatedAt())
            );
        }).toList();
        return new ExportData(headers, rows, truncated);
    }

    private <E extends Enum<E>> E parseEnum(Class<E> enumType, String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(enumType, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Giá trị " + field + " không hợp lệ: " + raw,
                    Map.of("fields", Map.of(field, "Giá trị không hợp lệ"))
            );
        }
    }

    private record ExportData(List<String> headers, List<List<Cell>> rows, boolean truncated) {}
}
