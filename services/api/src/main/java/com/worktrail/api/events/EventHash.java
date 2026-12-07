package com.worktrail.api.events;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.ZoneOffset;
import java.util.HexFormat;

/**
 * Hash definition shared by the web client and the API.
 *
 * <p>canonical = JCS-style JSON of every EventEnvelope field except hash,
 * with fields sorted, no whitespace, UTF-8, times as
 * {@code yyyy-MM-dd'T'HH:mm:ss.SSS'Z'} (UTC, milliseconds), and numbers
 * restricted to safe integers. hash = lowercase hex SHA-256(canonical).</p>
 */
public final class EventHash {

    public static final String GENESIS_PREV_HASH = "0".repeat(64);

    private static final DateTimeFormatter CANONICAL_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private EventHash() {
    }

    public static String compute(EventEnvelope event) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("eventId", event.eventId());
        node.put("vaultId", event.vaultId());
        node.put("deviceId", event.deviceId());
        node.put("seq", event.seq());
        node.put("type", event.type());
        node.put("occurredAt", CANONICAL_TIME.format(event.occurredAt().truncatedTo(ChronoUnit.MILLIS)));
        node.put("recordedAt", CANONICAL_TIME.format(event.recordedAt().truncatedTo(ChronoUnit.MILLIS)));
        node.put("actor", event.actor());
        node.set("payload", event.payload());
        node.put("prevHash", event.prevHash());

        String canonical = CanonicalJson.canonicalize(node);
        return sha256Hex(canonical);
    }

    public static String canonicalTime(java.time.Instant instant) {
        return CANONICAL_TIME.format(instant.truncatedTo(ChronoUnit.MILLIS));
    }

    public static String sha256Hex(String value) {
        return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required but unavailable", exception);
        }
    }
}
