package com.omnibid.controller;

import com.omnibid.common.ApiResponse;
import com.omnibid.dto.search.CreateSavedSearchRequest;
import com.omnibid.dto.search.SavedSearchResponse;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.service.SavedSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Saved Searches", description = "Quản lý bộ lọc tìm kiếm đã lưu của người dùng")
@RestController
@RequestMapping("/api/v1/me/saved-searches")
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER')")
public class SavedSearchController {

    private final SavedSearchService savedSearchService;

    @GetMapping
    @Operation(summary = "Danh sách bộ lọc tìm kiếm đã lưu (ưu tiên mới dùng nhất)")
    public ApiResponse<List<SavedSearchResponse>> getMySavedSearches(
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(savedSearchService.getMySavedSearches(CurrentUser.of(userDetails).id()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Lưu bộ lọc tìm kiếm mới (tối đa theo app.saved-search.max-per-user)")
    public ApiResponse<SavedSearchResponse> createSavedSearch(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateSavedSearchRequest request
    ) {
        return ApiResponse.ok(savedSearchService.createSavedSearch(CurrentUser.of(userDetails).id(), request));
    }

    @PostMapping("/{id}/use")
    @Operation(summary = "Ghi nhận lần sử dụng bộ lọc tìm kiếm đã lưu")
    public ApiResponse<SavedSearchResponse> useSavedSearch(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        return ApiResponse.ok(savedSearchService.useSavedSearch(CurrentUser.of(userDetails).id(), id));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa bộ lọc tìm kiếm đã lưu")
    public ResponseEntity<Void> deleteSavedSearch(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails userDetails
    ) {
        savedSearchService.deleteSavedSearch(CurrentUser.of(userDetails).id(), id);
        return ResponseEntity.noContent().build();
    }
}
