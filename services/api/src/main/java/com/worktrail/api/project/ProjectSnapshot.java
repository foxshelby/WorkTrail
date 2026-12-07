package com.worktrail.api.project;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

/**
 * An immutable project document stored as an object-storage snapshot. The
 * version is the object key, which gives the client optimistic-concurrency
 * control without a database.
 */
public record ProjectSnapshot(String projectId, String version, Instant savedAt, JsonNode project) {
}
