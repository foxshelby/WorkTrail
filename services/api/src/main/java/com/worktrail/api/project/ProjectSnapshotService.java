package com.worktrail.api.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.error.ApiException;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ProjectSnapshotService {

    private static final Pattern PROJECT_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$");
    private static final long MAX_PROJECT_BYTES = 2L * 1024 * 1024;

    private final S3Client s3Client;
    private final StorageProperties properties;
    private final ObjectMapper objectMapper;

    public ProjectSnapshotService(S3Client s3Client, StorageProperties properties, ObjectMapper objectMapper) {
        this.s3Client = s3Client;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public Optional<ProjectSnapshot> latest(String vaultId, String projectId) {
        requireProjectId(projectId);
        String prefix = prefix(vaultId, projectId);
        String latestKey = null;
        String continuationToken = null;

        try {
            do {
                ListObjectsV2Response page = s3Client.listObjectsV2(ListObjectsV2Request.builder()
                        .bucket(properties.bucket())
                        .prefix(prefix)
                        .maxKeys(1000)
                        .continuationToken(continuationToken)
                        .build());
                for (S3Object object : page.contents()) {
                    if (object.key().endsWith(".json")
                            && (latestKey == null || object.key().compareTo(latestKey) > 0)) {
                        latestKey = object.key();
                    }
                }
                continuationToken = Boolean.TRUE.equals(page.isTruncated())
                        ? page.nextContinuationToken() : null;
            } while (continuationToken != null);

            if (latestKey == null) {
                return Optional.empty();
            }
            return Optional.of(read(vaultId, projectId, latestKey));
        } catch (S3Exception exception) {
            throw storageError(exception);
        }
    }

    public ProjectSnapshot save(String vaultId, String projectId, String baseVersion, JsonNode project) {
        requireProjectId(projectId);
        if (project == null || !project.isObject()) {
            throw ApiException.badRequest("INVALID_PROJECT", "project must be a JSON object");
        }

        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(project);
        } catch (IOException exception) {
            throw ApiException.badRequest("INVALID_PROJECT", "project could not be serialized");
        }
        if (bytes.length > MAX_PROJECT_BYTES) {
            throw ApiException.payloadTooLarge("PROJECT_TOO_LARGE", "project document exceeds 2 MiB");
        }

        Optional<ProjectSnapshot> current = latest(vaultId, projectId);
        if (current.isPresent()) {
            if (baseVersion == null || baseVersion.isBlank()) {
                throw ApiException.conflict("VERSION_REQUIRED", "baseVersion is required for an existing project");
            }
            if (!current.get().version().equals(baseVersion)) {
                throw ApiException.conflict("VERSION_CONFLICT", "project has changed since the supplied baseVersion");
            }
        } else if (baseVersion != null && !baseVersion.isBlank()) {
            throw ApiException.conflict("VERSION_CONFLICT", "project has no snapshot for the supplied baseVersion");
        }

        String key = prefix(vaultId, projectId)
                + DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(java.time.ZoneOffset.UTC)
                        .format(Instant.now())
                + "-" + UUID.randomUUID().toString().substring(0, 8)
                + ".json";

        try {
            s3Client.putObject(PutObjectRequest.builder()
                    .bucket(properties.bucket())
                    .key(key)
                    .contentType("application/json")
                    .build(), RequestBody.fromBytes(bytes));
        } catch (S3Exception exception) {
            throw storageError(exception);
        }
        return new ProjectSnapshot(projectId, key, Instant.now(), project);
    }

    private ProjectSnapshot read(String vaultId, String projectId, String key) {
        try {
            ResponseBytes<GetObjectResponse> object = s3Client.getObjectAsBytes(GetObjectRequest.builder()
                    .bucket(properties.bucket())
                    .key(key)
                    .build());
            JsonNode project = objectMapper.readTree(object.asByteArray());
            if (project == null || !project.isObject()) {
                throw ApiException.badGateway("PROJECT_SNAPSHOT_INVALID", "stored project snapshot is not an object");
            }
            return new ProjectSnapshot(projectId, key, object.response().lastModified(), project);
        } catch (NoSuchKeyException exception) {
            throw ApiException.notFound("PROJECT_NOT_FOUND", "project does not exist");
        } catch (S3Exception exception) {
            throw storageError(exception);
        } catch (IOException exception) {
            throw ApiException.badGateway("PROJECT_SNAPSHOT_INVALID", "stored project snapshot is not valid JSON");
        }
    }

    private static void requireProjectId(String projectId) {
        if (projectId == null || !PROJECT_ID.matcher(projectId).matches()) {
            throw ApiException.badRequest("INVALID_PROJECT_ID", "projectId must match " + PROJECT_ID.pattern());
        }
    }

    private static String prefix(String vaultId, String projectId) {
        return "vaults/" + vaultId + "/projects/" + projectId + "/snapshots/";
    }

    private static ApiException storageError(S3Exception exception) {
        if (exception.statusCode() == 404) {
            return ApiException.notFound("PROJECT_NOT_FOUND", "project does not exist");
        }
        if (exception.statusCode() == 403) {
            return ApiException.forbidden("STORAGE_FORBIDDEN", "object storage denied the request");
        }
        return ApiException.badGateway("STORAGE_UNAVAILABLE", "object storage request failed");
    }
}
