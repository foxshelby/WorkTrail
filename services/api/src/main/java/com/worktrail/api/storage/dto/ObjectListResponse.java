package com.worktrail.api.storage.dto;

import java.util.List;

public record ObjectListResponse(
        List<ObjectSummary> items,
        String nextCursor,
        boolean truncated
) {
}
