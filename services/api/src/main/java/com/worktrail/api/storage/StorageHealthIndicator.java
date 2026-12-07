package com.worktrail.api.storage;

import com.worktrail.api.config.StorageProperties;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;

@Component
public class StorageHealthIndicator implements HealthIndicator {

    private final S3Client s3Client;
    private final StorageProperties properties;

    public StorageHealthIndicator(S3Client s3Client, StorageProperties properties) {
        this.s3Client = s3Client;
        this.properties = properties;
    }

    @Override
    public Health health() {
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(properties.bucket()).build());
            return Health.up().withDetail("bucket", properties.bucket()).build();
        } catch (Exception exception) {
            return Health.down()
                    .withDetail("bucket", properties.bucket())
                    .withException(exception)
                    .build();
        }
    }
}
