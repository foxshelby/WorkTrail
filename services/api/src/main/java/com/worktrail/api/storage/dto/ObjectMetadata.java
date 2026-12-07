package com.worktrail.api.storage.dto;

import java.time.Instant;
import java.util.Map;

public record ObjectMetadata(
        String key,
        long size,
        String etag,
        Instant lastModified,
        String versionId,
        String contentType,
        Map<String, String> metadata
) {
}
