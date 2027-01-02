package com.omnibid.dto.chat;

import com.omnibid.entity.ChatAttachment;
import com.omnibid.enums.ChatAttachmentScope;

import java.time.Instant;

public record ChatAttachmentResponse(
        Long id,
        ChatAttachmentScope scope,
        Long targetId,
        String url,
        String originalFilename,
        String contentType,
        long fileSizeBytes,
        Integer width,
        Integer height,
        Instant createdAt
) {
    public static ChatAttachmentResponse from(ChatAttachment entity) {
        return new ChatAttachmentResponse(
                entity.getId(),
                entity.getScope(),
                entity.getTargetId(),
                entity.getUrl(),
                entity.getOriginalFilename(),
                entity.getContentType(),
                entity.getFileSizeBytes(),
                entity.getWidth(),
                entity.getHeight(),
                entity.getCreatedAt()
        );
    }
}
