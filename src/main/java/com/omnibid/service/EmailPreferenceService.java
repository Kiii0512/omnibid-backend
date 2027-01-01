package com.omnibid.service;

import com.omnibid.dto.user.EmailPreferencesResponse;
import com.omnibid.dto.user.UpdateEmailPreferencesRequest;
import com.omnibid.enums.OptionalEmailType;

import java.util.Collection;
import java.util.Map;

public interface EmailPreferenceService {

    EmailPreferencesResponse getMyPreferences(Long userId);

    EmailPreferencesResponse updateMyPreferences(Long userId, UpdateEmailPreferencesRequest request);

    boolean isEnabled(Long userId, OptionalEmailType type);

    Map<Long, Boolean> isEnabledBatch(Collection<Long> userIds, OptionalEmailType type);
}
