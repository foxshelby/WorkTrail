package com.worktrail.api.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.error.ApiException;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class ProjectSnapshotService {

    private static final Pattern PROJECT_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$");

    private final S3Client s3Client;
    private final StorageProperties properties;
    private final ObjectMapper objectMapper;

    public ProjectSnapshotService(S3Client s3Client, StorageProperties properties, ObjectMapper objectMapper) {
        this.s3Client = s3Client;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * Lists the latest snapshot of every project in a vault.
     * Used by a new device to discover projects that only exist in object storage.
     */
    public List<ProjectSnapshot> listLatest(String vaultId) {
        String prefix = "vaults/" + vaultId + "/projects/";
        Map<String, String> latestKeys = new HashMap<>();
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
                    String key = object.key();
                    if (!key.endsWith(".json")) continue;
                    String rest = key.substring(prefix.length());
                    int marker = rest.indexOf("/snapshots/");
                    if (marker <= 0) continue;
                    String projectId = rest.substring(0, marker);
                    if (!PROJECT_ID.matcher(projectId).matches()) continue;
                    String existing = latestKeys.get(projectId);
                    if (existing == null || key.compareTo(existing) > 0) {
                        latestKeys.put(projectId, key);
                    }
                }
                continuationToken = Boolean.TRUE.equals(page.isTruncated())
                        ? page.nextContinuationToken() : null;
            } while (continuationToken != null);

            List<ProjectSnapshot> snapshots = new ArrayList<>();
            for (Map.Entry<String, String> entry : latestKeys.entrySet()) {
                snapshots.add(read(vaultId, entry.getKey(), entry.getValue()));
            }
            snapshots.sort(Comparator.comparing(
                    (ProjectSnapshot snapshot) -> snapshot.savedAt() == null
                            ? Instant.EPOCH : snapshot.savedAt()).reversed());
            return snapshots;
        } catch (S3Exception exception) {
            throw storageError(exception);
        }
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
