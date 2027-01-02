package com.omnibid.controller.admin;

import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.admin.AdminExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@Tag(name = "Admin - Exports", description = "Quản trị: xuất báo cáo CSV UTF-8 BOM an toàn")
@RestController
@RequestMapping("/api/v1/admin/exports")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminExportController {

    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final AdminExportService adminExportService;

    @GetMapping("/{resource}")
    @Operation(summary = "Xuất CSV UTF-8 BOM chống formula injection cho users, auctions, orders, reports, shops, reviews, audit-logs")
    public ResponseEntity<byte[]> exportCsv(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable String resource,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword
    ) {
        AdminExportService.CsvExportResult result = adminExportService.exportCsv(
                CurrentUser.of(userDetails), resource, from, to, status, keyword
        );
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(ContentDisposition.attachment().filename(result.filename()).build());
        headers.add("X-Content-Type-Options", "nosniff");
        headers.add("X-Export-Truncated", String.valueOf(result.truncated()));

        return ResponseEntity.ok()
                .headers(headers)
                .body(result.content());
    }
}
