package com.worktrail.api.storage;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

public interface ObjectPresigner {

    PresignedUrl presignPut(String key, String contentType, Duration ttl);

    PresignedUrl presignGet(String key, Duration ttl);

    record PresignedUrl(String url, Map<String, String> headers, Instant expiresAt) {
    }
}
