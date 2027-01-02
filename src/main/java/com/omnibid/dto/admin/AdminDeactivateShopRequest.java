package com.omnibid.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminDeactivateShopRequest(
        @NotBlank(message = "Lý do vô hiệu hóa gian hàng không được để trống")
        @Size(min = 5, max = 500, message = "Lý do vô hiệu hóa phải từ 5 đến 500 ký tự")
        String reason
) {}
