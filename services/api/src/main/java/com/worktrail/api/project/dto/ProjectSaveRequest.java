package com.worktrail.api.project.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

public record ProjectSaveRequest(String baseVersion, @NotNull JsonNode project) {
}
