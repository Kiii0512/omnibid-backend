package com.omnibid.dto.strike;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminCreateStrikeRequest(
        @NotBlank(message = "Lý do cảnh báo không được để trống")
        @Size(max = 500, message = "Lý do cảnh báo tối đa 500 ký tự")
        String reasonDetail
) {
}
