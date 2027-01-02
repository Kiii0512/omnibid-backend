package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminAuditLogItemResponse;
import com.omnibid.entity.AdminAuditLog;
import com.omnibid.entity.User;
import com.omnibid.repository.AdminAuditLogRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.impl.AdminAuditServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminAuditLogQueryTest {

    @Mock private AdminAuditLogRepository auditLogRepository;
    @Mock private UserRepository userRepository;

    private AdminAuditServiceImpl service;
    private final CurrentUser admin = new CurrentUser(99L, true);

    @BeforeEach
    void setUp() {
        service = new AdminAuditServiceImpl(auditLogRepository, userRepository);
    }

    @Test
    @DisplayName("searchLogs: lọc theo adminId/action/targetType/from..to và batch load tên + email admin")
    void searchLogs_FiltersAndBatchLoadsAdminUsers() {
        Instant ts = Instant.parse("2026-07-10T05:00:00Z");
        AdminAuditLog logEntry = AdminAuditLog.builder()
                .id(1L).adminId(99L).action("SHOP_DEACTIVATE").targetType("SHOP").targetId(5L)
                .detail("Vi phạm").createdAt(ts).build();

        when(auditLogRepository.searchAuditLogs(
                eq(99L), eq("SHOP_DEACTIVATE"), eq("SHOP"), eq(5L), any(Instant.class), any(Instant.class), any(Pageable.class)
        )).thenReturn(new PageImpl<>(List.of(logEntry)));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                User.builder().id(99L).fullName("Super Admin").email("admin@omnibid.local").build()
        ));

        PageResponse<AdminAuditLogItemResponse> page = service.searchLogs(
                admin, 99L, "SHOP_DEACTIVATE", "SHOP", 5L,
                LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 12), PageRequest.of(0, 20)
        );

        assertThat(page.getContent()).hasSize(1);
        AdminAuditLogItemResponse item = page.getContent().get(0);
        assertThat(item.adminName()).isEqualTo("Super Admin");
        assertThat(item.adminEmail()).isEqualTo("admin@omnibid.local");
        assertThat(item.action()).isEqualTo("SHOP_DEACTIVATE");
        verify(userRepository, never()).findById(any());

        assertThatThrownBy(() -> service.searchLogs(
                admin, null, null, null, null, LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 10), PageRequest.of(0, 20)
        )).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
