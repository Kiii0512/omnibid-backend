package com.omnibid.service.admin.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.config.DateTimeConfig;
import com.omnibid.dto.admin.AdminAuditLogItemResponse;
import com.omnibid.entity.AdminAuditLog;
import com.omnibid.entity.User;
import com.omnibid.repository.AdminAuditLogRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.AdminAuditService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AdminAuditServiceImpl implements AdminAuditService {

    private static final int MAX_DETAIL_LENGTH = 1000;
    private static final int MAX_PAGE_SIZE = 100;

    private final AdminAuditLogRepository adminAuditLogRepository;
    private final UserRepository userRepository;

    @Autowired
    public AdminAuditServiceImpl(
            AdminAuditLogRepository adminAuditLogRepository,
            UserRepository userRepository
    ) {
        this.adminAuditLogRepository = adminAuditLogRepository;
        this.userRepository = userRepository;
    }

    public AdminAuditServiceImpl(AdminAuditLogRepository adminAuditLogRepository) {
        this(adminAuditLogRepository, null);
    }

    @Override
    @Transactional
    public void record(Long adminId, String action, String targetType, Long targetId, String detail) {
        if (adminId == null || action == null || action.isBlank() || targetType == null || targetType.isBlank()) {
            return;
        }
        String normalizedDetail = null;
        if (detail != null && !detail.isBlank()) {
            String trimmed = detail.trim();
            normalizedDetail = trimmed.length() > MAX_DETAIL_LENGTH
                    ? trimmed.substring(0, MAX_DETAIL_LENGTH)
                    : trimmed;
        }
        AdminAuditLog entry = AdminAuditLog.builder()
                .adminId(adminId)
                .action(action.trim())
                .targetType(targetType.trim())
                .targetId(targetId)
                .detail(normalizedDetail)
                .build();
        adminAuditLogRepository.save(entry);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminAuditLogItemResponse> searchLogs(
            CurrentUser admin,
            Long adminId,
            String action,
            String targetType,
            Long targetId,
            LocalDate from,
            LocalDate to,
            Pageable pageable
    ) {
        AdminServiceSupport.requireAdmin(admin);
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Ngày bắt đầu không được lớn hơn ngày kết thúc",
                    Map.of("fields", Map.of("from", "Ngày bắt đầu phải nhỏ hơn hoặc bằng ngày kết thúc"))
            );
        }

        Instant fromInstant = from != null ? from.atStartOfDay(DateTimeConfig.DISPLAY_ZONE).toInstant() : null;
        Instant toInstant = to != null ? to.plusDays(1).atStartOfDay(DateTimeConfig.DISPLAY_ZONE).toInstant() : null;

        int pageIdx = pageable != null ? Math.max(0, pageable.getPageNumber()) : 0;
        int pageSize = pageable != null ? Math.min(Math.max(1, pageable.getPageSize()), MAX_PAGE_SIZE) : 20;
        Pageable effective = PageRequest.of(pageIdx, pageSize);

        String normAction = (action != null && !action.isBlank()) ? action.trim() : null;
        String normTarget = (targetType != null && !targetType.isBlank()) ? targetType.trim() : null;

        Page<AdminAuditLog> page = adminAuditLogRepository.searchAuditLogs(
                adminId, normAction, normTarget, targetId, fromInstant, toInstant, effective
        );
        List<AdminAuditLog> content = page.getContent();
        if (content.isEmpty()) {
            return PageResponse.from(page, a -> null);
        }

        Set<Long> adminIds = content.stream().map(AdminAuditLog::getAdminId).collect(Collectors.toSet());
        Map<Long, User> admins = (userRepository == null || adminIds.isEmpty())
                ? Collections.emptyMap()
                : userRepository.findAllById(adminIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        return PageResponse.from(page, entry -> {
            User actor = admins.get(entry.getAdminId());
            return new AdminAuditLogItemResponse(
                    entry.getId(),
                    entry.getAdminId(),
                    actor != null ? actor.getFullName() : null,
                    actor != null ? actor.getEmail() : null,
                    entry.getAction(),
                    entry.getTargetType(),
                    entry.getTargetId(),
                    entry.getDetail(),
                    entry.getCreatedAt()
            );
        });
    }
}
