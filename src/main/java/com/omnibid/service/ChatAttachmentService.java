package com.omnibid.service;

import com.omnibid.dto.chat.ChatAttachmentResponse;
import com.omnibid.enums.ChatAttachmentScope;
import com.omnibid.security.CurrentUser;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface ChatAttachmentService {

    ChatAttachmentResponse uploadImage(
            CurrentUser caller,
            ChatAttachmentScope scope,
            Long targetId,
            MultipartFile file
    );

    List<ChatAttachmentResponse> claimAndAttach(
            CurrentUser caller,
            ChatAttachmentScope scope,
            Long targetId,
            List<Long> attachmentIds,
            Long messageId
    );

    Map<Long, List<ChatAttachmentResponse>> loadByOrderMessageIds(Collection<Long> messageIds);

    Map<Long, List<ChatAttachmentResponse>> loadBySupportMessageIds(Collection<Long> messageIds);

    Map<Long, Long> countByOrderMessageIds(Collection<Long> messageIds);

    Map<Long, Long> countBySupportMessageIds(Collection<Long> messageIds);

    static String formatImagePreview(long attachmentCount) {
        if (attachmentCount <= 0) {
            return "";
        }
        return attachmentCount == 1 ? "[Hình ảnh]" : "[" + attachmentCount + " hình ảnh]";
    }
}
