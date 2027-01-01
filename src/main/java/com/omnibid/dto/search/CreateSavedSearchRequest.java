package com.omnibid.dto.search;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateSavedSearchRequest(
        @Size(max = 100, message = "Tên bộ lọc tìm kiếm tối đa 100 ký tự")
        String label,

        @Size(max = 150, message = "Từ khóa tìm kiếm tối đa 150 ký tự")
        String queryText,

        Long categoryId,

        @PositiveOrZero(message = "Giá tối thiểu không được âm")
        @Digits(integer = 15, fraction = 0, message = "Giá tối thiểu phải là số nguyên VND tối đa 15 chữ số")
        BigDecimal minPrice,

        @PositiveOrZero(message = "Giá tối đa không được âm")
        @Digits(integer = 15, fraction = 0, message = "Giá tối đa phải là số nguyên VND tối đa 15 chữ số")
        BigDecimal maxPrice,

        @Size(max = 40, message = "Kiểu sắp xếp không hợp lệ")
        String sortBy
) {}
