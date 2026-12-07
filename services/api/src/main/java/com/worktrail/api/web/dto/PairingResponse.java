package com.worktrail.api.web.dto;

import java.time.Instant;

public record PairingResponse(
        String vaultId,
        String deviceId,
        String token,
        Instant expiresAt
) {
}
