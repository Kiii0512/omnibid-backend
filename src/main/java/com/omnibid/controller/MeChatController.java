package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.chat.ChatConversationsResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.ChatConversationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Order Chat", description = "Danh sách cuộc hội thoại chat đơn hàng của người dùng hiện tại")
@RestController
@RequestMapping("/api/v1/me/chat")
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER')")
public class MeChatController {

    private final ChatConversationService chatConversationService;

    @GetMapping("/conversations")
    @Operation(summary = "Danh sách cuộc hội thoại chat đơn hàng phục vụ popup Chat trên Header và mini-chat")
    public ApiResponse<ChatConversationsResponse> getMyConversations(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false, defaultValue = "all") String filter,
            @RequestParam(required = false, defaultValue = "30") Integer size
    ) {
        return ApiResponse.ok(
                chatConversationService.getMyConversations(CurrentUser.of(userDetails).id(), filter, size)
        );
    }
}
