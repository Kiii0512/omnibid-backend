package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.chat.ChatAttachmentResponse;
import com.omnibid.enums.ChatAttachmentScope;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.ChatAttachmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Chat Attachments", description = "Tải ảnh đính kèm cho Order Chat và Support Chat qua Cloudinary")
@RestController
@RequestMapping("/api/v1/chat/attachments")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class ChatAttachmentController {

    private final ChatAttachmentService chatAttachmentService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Tải 1 ảnh raster hợp lệ (JPG/PNG/WEBP/GIF <= 10MB) lên Cloudinary để đính kèm tin nhắn")
    public ApiResponse<ChatAttachmentResponse> uploadImage(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam("file") MultipartFile file,
            @RequestParam("scope") ChatAttachmentScope scope,
            @RequestParam("targetId") Long targetId
    ) {
        return ApiResponse.ok(chatAttachmentService.uploadImage(
                CurrentUser.of(userDetails), scope, targetId, file
        ));
    }
}
