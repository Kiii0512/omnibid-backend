package com.omnibid.service.admin;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminBanUserResponse;
import com.omnibid.dto.admin.AdminUnbanUserResponse;
import com.omnibid.dto.admin.AdminUserResponse;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

public interface AdminUserService {

    PageResponse<AdminUserResponse> getUsers(CurrentUser admin, String keyword, UserStatus status, UserRole role, Pageable pageable);

    AdminBanUserResponse banUser(CurrentUser admin, Long userId, String reason);

    AdminUnbanUserResponse unbanUser(CurrentUser admin, Long userId, String reason);

    AdminUnbanUserResponse unbanUser(CurrentUser admin, Long userId, String reason, boolean resetWarnings);
}
