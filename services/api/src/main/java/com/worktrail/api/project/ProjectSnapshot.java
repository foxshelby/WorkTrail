package com.worktrail.api.project;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

/**
 * Historical project document stored as an immutable object-storage snapshot.
 * MySQL is now the authoritative store; snapshots are used for import/audit.
 */
public record ProjectSnapshot(String projectId, String version, Instant savedAt, JsonNode project) {
}
