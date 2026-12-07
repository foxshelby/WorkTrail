package com.worktrail.api.events;

import java.util.List;

public record VerificationResult(
        boolean valid,
        int eventCount,
        List<ChainResult> chains
) {
}
