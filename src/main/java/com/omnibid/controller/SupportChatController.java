package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.chat.MarkSupportChatReadResponse;
import com.omnibid.dto.chat.SendSupportChatMessageRequest;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.SupportChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Support Chat", description = "Trò chuyện hỗ trợ trực tiếp giữa người dùng và Quản trị viên")
@RestController
@RequestMapping("/api/v1/support-chat/me")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class SupportChatController {

    private final SupportChatService supportChatService;

    @GetMapping
    @Operation(summary = "Lấy lịch sử đoạn chat hỗ trợ cố định với Quản trị viên (không tạo dòng DB khi chưa từng nhắn)")
    public ApiResponse<SupportChatThreadResponse> getMyThread(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.ok(supportChatService.getMyThread(CurrentUser.of(userDetails), beforeId, size));
    }

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Gửi tin nhắn hỗ trợ tới Quản trị viên (tự khởi tạo luồng chat nếu chưa có)")
    public ApiResponse<SupportChatMessageResponse> sendMyMessage(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody SendSupportChatMessageRequest request
    ) {
        return ApiResponse.ok(supportChatService.sendMyMessage(CurrentUser.of(userDetails), request));
    }

    @PostMapping("/read")
    @Operation(summary = "Đánh dấu toàn bộ tin nhắn từ Quản trị viên là đã đọc")
    public ApiResponse<MarkSupportChatReadResponse> markMyRead(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(supportChatService.markMyRead(CurrentUser.of(userDetails)));
    }
}
