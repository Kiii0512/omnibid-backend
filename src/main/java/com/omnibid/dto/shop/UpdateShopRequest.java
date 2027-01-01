package com.omnibid.dto.shop;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateShopRequest(
        @NotBlank(message = "Tên gian hàng không được để trống")
        @Size(min = 2, max = 100, message = "Tên gian hàng phải từ 2 đến 100 ký tự")
        String shopName,

        @Size(min = 3, max = 120, message = "Slug phải từ 3 đến 120 ký tự")
        @Pattern(regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$", message = "Slug chỉ được gồm chữ thường, số và dấu gạch ngang")
        String slug,

        @Size(max = 1000, message = "Mô tả gian hàng tối đa 1000 ký tự")
        String description
) {}
