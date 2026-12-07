package com.worktrail.api.storage.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PresignRequest(
        @NotNull
        PresignOperation operation,

        @NotBlank
        @Size(max = 512)
        String key,

        @Size(max = 128)
        String contentType,

        @Min(1)
        Long sizeBytes
) {
}
