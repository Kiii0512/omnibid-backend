package com.omnibid.service.admin;

import com.omnibid.dto.admin.AdminDashboardResponse;
import com.omnibid.security.CurrentUser;

import java.time.LocalDate;

public interface AdminDashboardService {

    AdminDashboardResponse getDashboard(CurrentUser admin, LocalDate from, LocalDate to);
}
