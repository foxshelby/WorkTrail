package com.worktrail.api.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventChainTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DEVICE_A = "dev_" + "a".repeat(32);
    private static final String DEVICE_B = "dev_" + "b".repeat(32);
    private static final Instant TIME = Instant.parse("2026-12-06T15:00:00Z");

    @Test
    void acceptsAValidSingleDeviceChain() throws Exception {
        EventEnvelope first = envelope(ulid(1), DEVICE_A, 1, EventHash.GENESIS_PREV_HASH, "{\"n\":1}");
        EventEnvelope second = envelope(ulid(2), DEVICE_A, 2, first.hash(), "{\"n\":2}");
        EventEnvelope third = envelope(ulid(3), DEVICE_A, 3, second.hash(), "{\"n\":3}");

        VerificationResult result = new EventChainVerifier().verify("vault-a", java.util.List.of(first, second, third));

        assertTrue(result.valid());
        assertEquals(3, result.eventCount());
        assertEquals(1, result.chains().size());
        ChainResult chain = result.chains().get(0);
        assertTrue(chain.valid());
        assertEquals(DEVICE_A, chain.deviceId());
        assertEquals(1, chain.firstSeq());
        assertEquals(3, chain.lastSeq());
        assertFalse(chain.partial());
    }

    @Test
    void rejectsTamperedPayload() throws Exception {
        EventEnvelope valid = envelope(ulid(1), DEVICE_A, 1, EventHash.GENESIS_PREV_HASH, "{\"n\":1}");
        EventEnvelope tampered = new EventEnvelope(
                valid.eventId(), valid.vaultId(), valid.deviceId(), valid.seq(), valid.type(),
                valid.occurredAt(), valid.recordedAt(), valid.actor(),
                MAPPER.readTree("{\"n\":999}"), valid.prevHash(), valid.hash());

        VerificationResult result = new EventChainVerifier().verify("vault-a", java.util.List.of(tampered));

        assertFalse(result.valid());
        assertFalse(result.chains().get(0).errors().isEmpty());
    }

    @Test
    void rejectsBrokenPreviousHash() throws Exception {
        EventEnvelope first = envelope(ulid(1), DEVICE_A, 1, EventHash.GENESIS_PREV_HASH, "{\"n\":1}");
        EventEnvelope second = envelope(ulid(2), DEVICE_A, 2, EventHash.GENESIS_PREV_HASH, "{\"n\":2}");

        VerificationResult result = new EventChainVerifier().verify("vault-a", java.util.List.of(first, second));

        assertFalse(result.valid());
    }

    @Test
    void rejectsSequenceGap() throws Exception {
        EventEnvelope first = envelope(ulid(1), DEVICE_A, 1, EventHash.GENESIS_PREV_HASH, "{\"n\":1}");
        EventEnvelope third = envelope(ulid(3), DEVICE_A, 3, first.hash(), "{\"n\":3}");

        VerificationResult result = new EventChainVerifier().verify("vault-a", java.util.List.of(first, third));

        assertFalse(result.valid());
        assertTrue(result.chains().get(0).errors().stream().anyMatch(error -> error.contains("seq must be 2")));
    }

    @Test
    void verifiesMultipleDeviceChainsIndependently() throws Exception {
        EventEnvelope a1 = envelope(ulid(1), DEVICE_A, 1, EventHash.GENESIS_PREV_HASH, "{\"n\":1}");
        EventEnvelope a2 = envelope(ulid(2), DEVICE_A, 2, a1.hash(), "{\"n\":2}");
        EventEnvelope b1 = envelope(ulid(3), DEVICE_B, 1, EventHash.GENESIS_PREV_HASH, "{\"n\":1}");

        VerificationResult result = new EventChainVerifier().verify("vault-a", java.util.List.of(a1, a2, b1));

        assertTrue(result.valid());
        assertEquals(2, result.chains().size());
    }

    @Test
    void rejectsFloatingPointPayload() throws Exception {
        EventEnvelope event = new EventEnvelope(
                ulid(1), "vault-a", DEVICE_A, 1, "NOTE_ADDED", TIME, TIME, "tester",
                MAPPER.readTree("{\"x\":1.5}"), EventHash.GENESIS_PREV_HASH, "0".repeat(64));

        VerificationResult result = new EventChainVerifier().verify("vault-a", java.util.List.of(event));

        assertFalse(result.valid());
        assertTrue(result.chains().get(0).errors().stream()
                .anyMatch(error -> error.contains("floating point")));
    }

    @Test
    void rejectsVaultMismatch() throws Exception {
        EventEnvelope event = envelope(ulid(1), DEVICE_A, 1, EventHash.GENESIS_PREV_HASH, "{\"n\":1}");

        VerificationResult result = new EventChainVerifier().verify("vault-b", java.util.List.of(event));

        assertFalse(result.valid());
    }

    static EventEnvelope envelope(String eventId, String deviceId, long seq, String prevHash, String payload)
            throws Exception {
        EventEnvelope draft = new EventEnvelope(
                eventId,
                "vault-a",
                deviceId,
                seq,
                "NOTE_ADDED",
                TIME,
                TIME,
                "tester",
                MAPPER.readTree(payload),
                prevHash,
                "0".repeat(64));
        String hash = EventHash.compute(draft);
        return new EventEnvelope(
                draft.eventId(),
                draft.vaultId(),
                draft.deviceId(),
                draft.seq(),
                draft.type(),
                draft.occurredAt(),
                draft.recordedAt(),
                draft.actor(),
                draft.payload(),
                draft.prevHash(),
                hash);
    }

    static String ulid(long sequence) {
        return String.format("01J%023d", sequence);
    }
}
