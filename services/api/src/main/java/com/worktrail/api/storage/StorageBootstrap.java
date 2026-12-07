package com.worktrail.api.storage;

import com.worktrail.api.config.StorageProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyExistsException;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;

/**
 * Optional local-development convenience: create the evidence bucket when it is
 * missing (s3rver/MinIO do not create buckets automatically). Disabled by
 * default because production buckets normally come from infrastructure as code.
 */
@Component
public class StorageBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StorageBootstrap.class);

    private final S3Client s3Client;
    private final StorageProperties properties;
    private final boolean autoCreate;

    public StorageBootstrap(S3Client s3Client,
                            StorageProperties properties,
                            @Value("${worktrail.storage.auto-create-bucket:false}") boolean autoCreate) {
        this.s3Client = s3Client;
        this.properties = properties;
        this.autoCreate = autoCreate;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!autoCreate) {
            return;
        }
        String bucket = properties.bucket();
        for (int attempt = 1; attempt <= 10; attempt++) {
            try {
                s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
                log.info("S3 bucket exists: {}", bucket);
                return;
            } catch (BucketAlreadyExistsException | BucketAlreadyOwnedByYouException exception) {
                return;
            } catch (Exception exception) {
                if (attempt == 10) {
                    log.warn("S3 bucket {} is not available; uploads will fail until storage is configured: {}",
                            bucket, exception.getMessage());
                    return;
                }
                try {
                    s3Client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
                    log.info("Created S3 bucket: {}", bucket);
                    return;
                } catch (BucketAlreadyExistsException | BucketAlreadyOwnedByYouException exists) {
                    return;
                } catch (Exception createFailure) {
                    log.debug("S3 not ready yet (attempt {}): {}", attempt, createFailure.getMessage());
                    sleep();
                }
            }
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
