package com.worktrail.api.storage;

import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.error.ApiException;
import com.worktrail.api.storage.dto.ObjectListResponse;
import com.worktrail.api.storage.dto.ObjectMetadata;
import com.worktrail.api.storage.dto.ObjectSummary;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.util.List;
import java.util.Map;

@Service
public class S3StorageService {

    private final S3Client s3Client;
    private final StorageProperties properties;
    private final StorageKeyPolicy keyPolicy;

    public S3StorageService(S3Client s3Client, StorageProperties properties, StorageKeyPolicy keyPolicy) {
        this.s3Client = s3Client;
        this.properties = properties;
        this.keyPolicy = keyPolicy;
    }

    public ObjectListResponse list(String vaultId, String prefix, String cursor, int limit) {
        String fullPrefix = keyPolicy.listPrefix(vaultId, prefix);
        ListObjectsV2Request.Builder request = ListObjectsV2Request.builder()
                .bucket(properties.bucket())
                .prefix(fullPrefix)
                .maxKeys(limit);
        if (cursor != null && !cursor.isBlank()) {
            request.continuationToken(cursor);
        }

        try {
            ListObjectsV2Response response = s3Client.listObjectsV2(request.build());
            List<ObjectSummary> items = response.contents().stream()
                    .map(S3StorageService::toSummary)
                    .toList();
            return new ObjectListResponse(
                    items,
                    response.nextContinuationToken(),
                    Boolean.TRUE.equals(response.isTruncated()));
        } catch (S3Exception exception) {
            throw storageError(exception);
        }
    }

    public ObjectMetadata head(String vaultId, String key) {
        keyPolicy.validateGet(vaultId, key);
        try {
            HeadObjectResponse response = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(properties.bucket())
                    .key(key)
                    .build());
            return new ObjectMetadata(
                    key,
                    response.contentLength() == null ? 0 : response.contentLength(),
                    response.eTag(),
                    response.lastModified(),
                    response.versionId(),
                    response.contentType(),
                    response.metadata() == null ? Map.of() : Map.copyOf(response.metadata()));
        } catch (NoSuchKeyException exception) {
            throw ApiException.notFound("OBJECT_NOT_FOUND", "object does not exist");
        } catch (S3Exception exception) {
            throw storageError(exception);
        }
    }

    private static ObjectSummary toSummary(S3Object object) {
        return new ObjectSummary(
                object.key(),
                object.size() == null ? 0 : object.size(),
                object.lastModified(),
                object.eTag());
    }

    private static ApiException storageError(S3Exception exception) {
        if (exception.statusCode() == 404) {
            return ApiException.notFound("OBJECT_NOT_FOUND", "object does not exist");
        }
        if (exception.statusCode() == 403) {
            return ApiException.forbidden("STORAGE_FORBIDDEN", "object storage denied the request");
        }
        return ApiException.badGateway("STORAGE_UNAVAILABLE", "object storage request failed");
    }
}
