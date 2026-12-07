package com.worktrail.api.storage.dto;

import java.time.Instant;
import java.util.Map;

public record PresignResponse(
        String url,
        String method,
        String key,
        Map<String, String> headers,
        Instant expiresAt
) {
}
