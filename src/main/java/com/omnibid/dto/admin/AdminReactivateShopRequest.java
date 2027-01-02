package com.omnibid.dto.admin;

import jakarta.validation.constraints.Size;

public record AdminReactivateShopRequest(
        @Size(max = 500, message = "Ghi chú kích hoạt lại tối đa 500 ký tự")
        String note
) {}
