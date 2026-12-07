package com.worktrail.api.events;

import java.util.List;

public record ChainResult(
        String deviceId,
        int count,
        long firstSeq,
        long lastSeq,
        boolean partial,
        boolean valid,
        List<String> errors
) {
}
