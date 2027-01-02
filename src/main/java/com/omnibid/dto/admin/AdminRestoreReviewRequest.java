package com.omnibid.dto.admin;

import jakarta.validation.constraints.Size;

public record AdminRestoreReviewRequest(
        @Size(max = 500, message = "Ghi chú khôi phục tối đa 500 ký tự")
        String note
) {}
