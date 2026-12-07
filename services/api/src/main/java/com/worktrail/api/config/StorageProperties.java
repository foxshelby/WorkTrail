package com.worktrail.api.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@ConfigurationProperties(prefix = "worktrail.storage")
@Validated
public record StorageProperties(
        @NotBlank String endpoint,
        @NotBlank String publicEndpoint,
        @NotBlank String region,
        @NotBlank String bucket,
        @NotBlank String accessKey,
        @NotBlank String secretKey,
        boolean pathStyle,
        boolean chunkedEncoding,
        @NotNull Duration presignTtl,
        @Min(1) long maxSinglePutBytes,
        @DefaultValue("true") boolean conditionalWrite
) {
}
