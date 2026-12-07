package com.worktrail.api.project.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

public record ProjectSnapshotResponse(String projectId, String version, Instant savedAt, JsonNode project) {
}
