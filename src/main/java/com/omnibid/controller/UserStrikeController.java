package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.strike.UserStrikesOverviewResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.UserStrikeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Users - Strikes", description = "Xem cảnh báo vi phạm của tài khoản hiện tại")
@RestController
@RequestMapping("/api/v1/me/strikes")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class UserStrikeController {

    private final UserStrikeService userStrikeService;

    @GetMapping
    @Operation(summary = "Xem tổng quan cảnh báo và lịch sử strike của chính mình")
    public ApiResponse<UserStrikesOverviewResponse> getMyStrikes(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(userStrikeService.getMyStrikes(CurrentUser.of(userDetails).id()));
    }
}
