package com.worktrail.api.project.dto;

import java.time.Instant;

public record ProjectSaveResponse(String projectId, String version, Instant savedAt) {
}
