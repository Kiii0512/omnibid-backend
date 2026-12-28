package com.omnibid.dto.auth;

import com.omnibid.common.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ResetPasswordRequest(
        @NotBlank(message = "Email không được để trống")
        @Email(message = "Định dạng email không hợp lệ")
        String email,

        @NotBlank(message = "Mã xác nhận không được để trống")
        @Pattern(regexp = "^\\d{6}$", message = "Mã xác nhận phải gồm đúng 6 chữ số")
        String code,

        @NotBlank(message = "Mật khẩu mới không được để trống")
        @MaxUtf8Bytes(value = 72, message = "Mật khẩu mới không được vượt quá 72 byte UTF-8")
        @Pattern(
                regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,}$",
                message = "Mật khẩu mới phải có ít nhất 8 ký tự, gồm ít nhất 1 chữ hoa, 1 chữ thường và 1 chữ số"
        )
        String newPassword
) {}
