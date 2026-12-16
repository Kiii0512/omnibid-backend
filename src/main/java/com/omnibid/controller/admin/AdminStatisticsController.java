package com.omnibid.controller.admin;

import io.swagger.v3.oas.annotations.tags.Tag;
import com.omnibid.common.ApiResponse;
import com.omnibid.dto.admin.AdminStatisticsResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.admin.AdminStatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin - Statistics", description = "Quản trị: thống kê tích lũy")
@RestController
@RequestMapping("/api/v1/admin/statistics")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminStatisticsController {

    private final AdminStatisticsService adminStatisticsService;

    @GetMapping
    public ApiResponse<AdminStatisticsResponse> getStatistics(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(adminStatisticsService.getStatistics(CurrentUser.of(userDetails)));
    }
}
