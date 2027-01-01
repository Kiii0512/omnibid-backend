package com.omnibid.service.impl;

import com.omnibid.dto.user.EmailPreferencesResponse;
import com.omnibid.dto.user.UpdateEmailPreferencesRequest;
import com.omnibid.entity.UserEmailPreference;
import com.omnibid.enums.OptionalEmailType;
import com.omnibid.repository.UserEmailPreferenceRepository;
import com.omnibid.service.EmailPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EmailPreferenceServiceImpl implements EmailPreferenceService {

    private final UserEmailPreferenceRepository preferenceRepository;

    @Override
    @Transactional(readOnly = true)
    public EmailPreferencesResponse getMyPreferences(Long userId) {
        return preferenceRepository.findById(userId)
                .map(this::toResponse)
                .orElseGet(() -> new EmailPreferencesResponse(true, true, true, false, null));
    }

    @Override
    @Transactional
    public EmailPreferencesResponse updateMyPreferences(Long userId, UpdateEmailPreferencesRequest request) {
        UserEmailPreference pref = preferenceRepository.findById(userId)
                .orElseGet(() -> UserEmailPreference.builder().userId(userId).build());

        pref.setLeaderEndingSoonEmail(Boolean.TRUE.equals(request.leaderEndingSoonEmail()));
        pref.setWatchlistOpeningSoonEmail(Boolean.TRUE.equals(request.watchlistOpeningSoonEmail()));
        pref.setNewReviewEmail(Boolean.TRUE.equals(request.newReviewEmail()));
        pref.setSavedSearchEmail(Boolean.TRUE.equals(request.savedSearchEmail()));

        UserEmailPreference saved = preferenceRepository.saveAndFlush(pref);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isEnabled(Long userId, OptionalEmailType type) {
        if (userId == null || type == null) {
            return false;
        }
        return preferenceRepository.findById(userId)
                .map(pref -> readFlag(pref, type))
                .orElseGet(() -> defaultFor(type));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Boolean> isEnabledBatch(Collection<Long> userIds, OptionalEmailType type) {
        if (userIds == null || userIds.isEmpty() || type == null) {
            return Collections.emptyMap();
        }
        Map<Long, UserEmailPreference> stored = preferenceRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEmailPreference::getUserId, Function.identity(), (a, b) -> a));
        boolean defaultValue = defaultFor(type);
        Map<Long, Boolean> result = new HashMap<>(userIds.size());
        for (Long uid : userIds) {
            UserEmailPreference pref = stored.get(uid);
            result.put(uid, pref != null ? readFlag(pref, type) : defaultValue);
        }
        return result;
    }

    private boolean readFlag(UserEmailPreference pref, OptionalEmailType type) {
        return switch (type) {
            case LEADER_ENDING_SOON -> pref.isLeaderEndingSoonEmail();
            case WATCHLIST_OPENING_SOON -> pref.isWatchlistOpeningSoonEmail();
            case NEW_REVIEW -> pref.isNewReviewEmail();
            case SAVED_SEARCH_MATCH -> pref.isSavedSearchEmail();
        };
    }

    public static boolean defaultFor(OptionalEmailType type) {
        return type != OptionalEmailType.SAVED_SEARCH_MATCH;
    }

    private EmailPreferencesResponse toResponse(UserEmailPreference pref) {
        return new EmailPreferencesResponse(
                pref.isLeaderEndingSoonEmail(),
                pref.isWatchlistOpeningSoonEmail(),
                pref.isNewReviewEmail(),
                pref.isSavedSearchEmail(),
                pref.getUpdatedAt()
        );
    }
}
