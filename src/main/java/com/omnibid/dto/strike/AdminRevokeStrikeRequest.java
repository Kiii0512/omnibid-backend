package com.omnibid.dto.strike;

import jakarta.validation.constraints.Size;

public record AdminRevokeStrikeRequest(
        @Size(max = 500, message = "Lý do thu hồi tối đa 500 ký tự")
        String revokeReason
) {
}
