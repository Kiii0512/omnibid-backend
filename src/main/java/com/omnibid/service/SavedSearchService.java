package com.omnibid.service;

import com.omnibid.dto.search.CreateSavedSearchRequest;
import com.omnibid.dto.search.SavedSearchResponse;

import java.util.List;

public interface SavedSearchService {

    List<SavedSearchResponse> getMySavedSearches(Long userId);

    SavedSearchResponse createSavedSearch(Long userId, CreateSavedSearchRequest request);

    SavedSearchResponse useSavedSearch(Long userId, Long savedSearchId);

    void deleteSavedSearch(Long userId, Long savedSearchId);
}
