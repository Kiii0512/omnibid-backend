package com.omnibid.dto.bid;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record AutoBidRequest(
        @NotNull(message = "Giá trần tự động không được để trống")
        @Positive(message = "Giá trần tự động phải lớn hơn 0")
        @Digits(integer = 15, fraction = 0, message = "Giá trần tự động phải là số nguyên VND")
        BigDecimal maxAmount
) {
}
