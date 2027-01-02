package com.omnibid.controller.admin;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.admin.AdminAnomaliesResponse;
import com.omnibid.enums.AnomalySeverity;
import com.omnibid.enums.AnomalyType;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.admin.AdminAnomalyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin - Anomalies", description = "Quản trị: giám sát phiên đấu giá có dấu hiệu bất thường")
@RestController
@RequestMapping("/api/v1/admin/anomalies")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminAnomalyController {

    private final AdminAnomalyService adminAnomalyService;

    @GetMapping
    @Operation(summary = "Quét và trả danh sách các phiên đấu giá có tín hiệu bất thường theo quy tắc hành vi minh bạch")
    public ApiResponse<AdminAnomaliesResponse> getAnomalies(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) AnomalyType type,
            @RequestParam(required = false) AnomalySeverity minSeverity,
            @RequestParam(required = false, defaultValue = "50") Integer limit
    ) {
        return ApiResponse.ok(adminAnomalyService.detectAnomalies(CurrentUser.of(userDetails), type, minSeverity, limit));
    }
}
