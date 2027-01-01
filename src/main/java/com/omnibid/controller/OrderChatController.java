package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.chat.MarkOrderChatReadResponse;
import com.omnibid.dto.chat.OrderChatMessageResponse;
import com.omnibid.dto.chat.OrderChatResponse;
import com.omnibid.dto.chat.SendOrderChatMessageRequest;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.OrderChatService;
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

@Tag(name = "Order Chat", description = "Trò chuyện 1-1 gắn theo đơn hàng giữa người mua và người bán")
@RestController
@RequestMapping("/api/v1/orders/{orderId}/chat")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class OrderChatController {

    private final OrderChatService orderChatService;

    @GetMapping("/messages")
    @Operation(summary = "Lấy lịch sử tin nhắn của đơn hàng (hỗ trợ phân trang ngược theo beforeId)")
    public ApiResponse<OrderChatResponse> getMessages(
            @PathVariable Long orderId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.ok(orderChatService.getMessages(CurrentUser.of(userDetails), orderId, beforeId, size));
    }

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Gửi tin nhắn mới trong đơn hàng đang mở (chỉ người mua/người bán)")
    public ApiResponse<OrderChatMessageResponse> sendMessage(
            @PathVariable Long orderId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody SendOrderChatMessageRequest request
    ) {
        return ApiResponse.ok(orderChatService.sendMessage(CurrentUser.of(userDetails), orderId, request));
    }

    @PostMapping("/read")
    @Operation(summary = "Đánh dấu toàn bộ tin nhắn từ đối phương trong đơn hàng là đã đọc")
    public ApiResponse<MarkOrderChatReadResponse> markAsRead(
            @PathVariable Long orderId,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(orderChatService.markAsRead(CurrentUser.of(userDetails), orderId));
    }
}
