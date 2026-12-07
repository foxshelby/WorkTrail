package com.worktrail.api.storage.dto;

import java.time.Instant;

public record ObjectSummary(
        String key,
        long size,
        Instant lastModified,
        String etag
) {
}
