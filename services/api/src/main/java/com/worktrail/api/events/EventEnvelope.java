package com.worktrail.api.events;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * One immutable event in a device-local hash chain.
 *
 * <p>The client computes {@code hash} over the canonical JSON of every other
 * field (see EventHash). {@code prevHash} is the previous event's hash for the
 * same device, or 64 zeroes for a device's first event. The server recomputes
 * and verifies the chain; it never rewrites events.</p>
 */
public record EventEnvelope(
        @NotBlank
        @Pattern(regexp = "^[0-7][0-9A-HJKMNP-TV-Z]{25}$")
        String eventId,

        @NotBlank
        @Pattern(regexp = "^[a-z0-9][a-z0-9-]{2,63}$")
        String vaultId,

        @NotBlank
        @Pattern(regexp = "^dev_[0-9a-f]{32}$")
        String deviceId,

        @Min(1)
        long seq,

        @NotBlank
        @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,63}$")
        String type,

        @NotNull
        Instant occurredAt,

        @NotNull
        Instant recordedAt,

        @NotBlank
        @Size(max = 80)
        String actor,

        @NotNull
        JsonNode payload,

        @NotBlank
        @Pattern(regexp = "^[0-9a-f]{64}$")
        String prevHash,

        @NotBlank
        @Pattern(regexp = "^[0-9a-f]{64}$")
        String hash
) {
}
