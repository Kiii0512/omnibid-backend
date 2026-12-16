package com.omnibid.service.admin;

import com.omnibid.dto.admin.AdminStatisticsResponse;
import com.omnibid.security.CurrentUser;

public interface AdminStatisticsService {

    AdminStatisticsResponse getStatistics(CurrentUser admin);
}
