package com.worktrail.api.events;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record EventVerificationRequest(
        @NotEmpty
        @Size(max = 1000)
        List<@Valid EventEnvelope> events
) {
}
