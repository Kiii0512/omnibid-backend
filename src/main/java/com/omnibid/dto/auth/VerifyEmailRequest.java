package com.omnibid.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyEmailRequest(
        @NotBlank(message = "Mã xác nhận không được để trống")
        @Pattern(regexp = "^\\d{6}$", message = "Mã xác nhận phải gồm đúng 6 chữ số")
        String code
) {}
