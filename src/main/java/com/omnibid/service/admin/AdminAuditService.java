package com.omnibid.service.admin;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminAuditLogItemResponse;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

public interface AdminAuditService {

    void record(Long adminId, String action, String targetType, Long targetId, String detail);

    PageResponse<AdminAuditLogItemResponse> searchLogs(
            CurrentUser admin,
            Long adminId,
            String action,
            String targetType,
            Long targetId,
            LocalDate from,
            LocalDate to,
            Pageable pageable
    );
}
