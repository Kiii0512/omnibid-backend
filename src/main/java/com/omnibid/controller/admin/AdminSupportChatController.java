package com.omnibid.controller.admin;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.admin.AdminSupportConversationsResponse;
import com.omnibid.dto.admin.AdminSupportUserSearchItem;
import com.omnibid.dto.chat.MarkSupportChatReadResponse;
import com.omnibid.dto.chat.SendSupportChatMessageRequest;
import com.omnibid.dto.chat.SupportChatMessageResponse;
import com.omnibid.dto.chat.SupportChatThreadResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.admin.AdminSupportChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Admin - Support Chat", description = "Quản trị: trò chuyện hỗ trợ trực tiếp với bất kỳ người dùng nào")
@RestController
@RequestMapping("/api/v1/admin/support-chat")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminSupportChatController {

    private final AdminSupportChatService adminSupportChatService;

    @GetMapping("/conversations")
    @Operation(summary = "Danh sách cuộc hội thoại hỗ trợ đã phát sinh cùng tổng số tin chưa đọc toàn cục")
    public ApiResponse<AdminSupportConversationsResponse> getConversations(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false, defaultValue = "all") String filter,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.ok(adminSupportChatService.getConversations(
                CurrentUser.of(userDetails), filter, keyword, size
        ));
    }

    @GetMapping("/users")
    @Operation(summary = "Tìm bất kỳ người dùng nào (kể cả chưa từng nhắn tin hoặc BANNED) để chủ động nhắn tin")
    public ApiResponse<List<AdminSupportUserSearchItem>> searchUsers(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.ok(adminSupportChatService.searchUsers(CurrentUser.of(userDetails), keyword, size));
    }

    @GetMapping("/users/{userId}/messages")
    @Operation(summary = "Lấy lịch sử đoạn chat hỗ trợ với 1 người dùng (trả virtual rỗng nếu chưa có dòng DB)")
    public ApiResponse<SupportChatThreadResponse> getUserThread(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long userId,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.ok(adminSupportChatService.getUserThread(
                CurrentUser.of(userDetails), userId, beforeId, size
        ));
    }

    @PostMapping("/users/{userId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Quản trị viên gửi tin nhắn hỗ trợ tới bất kỳ người dùng nào (tự khởi tạo luồng nếu chưa có)")
    public ApiResponse<SupportChatMessageResponse> sendMessageToUser(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long userId,
            @Valid @RequestBody SendSupportChatMessageRequest request
    ) {
        return ApiResponse.ok(adminSupportChatService.sendMessageToUser(
                CurrentUser.of(userDetails), userId, request
        ));
    }

    @PostMapping("/users/{userId}/read")
    @Operation(summary = "Đánh dấu toàn bộ tin nhắn từ người dùng là đã đọc")
    public ApiResponse<MarkSupportChatReadResponse> markUserMessagesRead(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long userId
    ) {
        return ApiResponse.ok(adminSupportChatService.markUserMessagesRead(CurrentUser.of(userDetails), userId));
    }
}
