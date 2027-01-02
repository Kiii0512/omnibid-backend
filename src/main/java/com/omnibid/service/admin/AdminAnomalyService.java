package com.omnibid.service.admin;

import com.omnibid.dto.admin.AdminAnomaliesResponse;
import com.omnibid.enums.AnomalySeverity;
import com.omnibid.enums.AnomalyType;
import com.omnibid.security.CurrentUser;

public interface AdminAnomalyService {

    AdminAnomaliesResponse detectAnomalies(
            CurrentUser admin,
            AnomalyType type,
            AnomalySeverity minSeverity,
            Integer limit
    );
}
