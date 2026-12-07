package com.worktrail.api.storage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.domain.VaultIds;
import com.worktrail.api.error.ApiException;
import com.worktrail.api.security.DevicePrincipal;
import com.worktrail.api.storage.dto.ObjectUploadResponse;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;

/**
 * Writes evidence through the API instead of handing browsers a presigned PUT.
 *
 * <p>This is the path used when the OSS bucket has no CORS rule: the browser
 * uploads to the API over the same origin, and the API streams the bytes to
 * object storage. Blob keys are content-addressed and the server verifies the
 * SHA-256; event/anchor objects must be JSON objects.</p>
 */
@Service
public class ObjectUploadService {

    private final S3Client s3Client;
    private final StorageProperties properties;
    private final StorageKeyPolicy keyPolicy;
    private final ObjectMapper objectMapper;

    public ObjectUploadService(
            S3Client s3Client,
            StorageProperties properties,
            StorageKeyPolicy keyPolicy,
            ObjectMapper objectMapper) {
        this.s3Client = s3Client;
        this.properties = properties;
        this.keyPolicy = keyPolicy;
        this.objectMapper = objectMapper;
    }

    public ObjectUploadResponse upload(
            DevicePrincipal principal,
            String vaultId,
            String key,
            MultipartFile file,
            String contentType) {
        if (principal == null) {
            throw ApiException.unauthorized("UNAUTHORIZED", "a paired device token is required");
        }
        VaultIds.requireValid(vaultId);
        VaultIds.requireMatch(principal.vaultId(), vaultId);

        StorageKeyPolicy.PutKind kind = keyPolicy.classifyPut(vaultId, principal.deviceId(), key);
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("EMPTY_FILE", "file must not be empty");
        }
        long size = file.getSize();
        if (size > properties.maxSinglePutBytes()) {
            throw ApiException.payloadTooLarge(
                    "OBJECT_TOO_LARGE",
                    "upload is limited to " + properties.maxSinglePutBytes() + " bytes");
        }

        String effectiveContentType = effectiveContentType(file, contentType);
        validateContentType(kind, effectiveContentType);

        // MultipartFile.getInputStream() may return the same, already-read
        // Tomcat part stream on every call. Copy once to a private temp file so
        // hashing, JSON validation and the S3 upload all read a fresh stream.
        Path temp = null;
        String sha256 = null;
        try {
            temp = Files.createTempFile("worktrail-upload-", ".bin");
            file.transferTo(temp);

            if (kind == StorageKeyPolicy.PutKind.BLOB) {
                sha256 = sha256(temp);
                String expected = key.substring(key.lastIndexOf('/') + 1);
                if (!sha256.equals(expected)) {
                    throw ApiException.badRequest(
                            "BLOB_HASH_MISMATCH",
                            "blob key must equal the lowercase SHA-256 of the uploaded bytes");
                }
            } else {
                validateJsonObject(temp);
            }

            PutObjectRequest.Builder requestBuilder = PutObjectRequest.builder()
                    .bucket(properties.bucket())
                    .key(key)
                    .contentType(effectiveContentType)
                    .contentLength(size)
                    .metadata(sha256 == null ? Map.of() : Map.of("sha256", sha256));
            PutObjectRequest unconditionalRequest = requestBuilder.build();
            PutObjectRequest conditionalRequest = requestBuilder.ifNoneMatch("*").build();
            RequestBody requestBody = RequestBody.fromFile(temp);

            if (!properties.conditionalWrite()) {
                // Aliyun OSS rejects If-None-Match with 400 NotImplemented; skip
                // the guaranteed-to-fail request when configured for OSS.
                return uploadWithoutCondition(
                        unconditionalRequest, requestBody, kind, key, size, sha256,
                        effectiveContentType, originalFilename(file));
            }
            try {
                PutObjectResponse response = s3Client.putObject(conditionalRequest, requestBody);
                return toResponse(key, size, sha256, response.eTag(), response.versionId(),
                        effectiveContentType, originalFilename(file));
            } catch (S3Exception exception) {
                if (isConditionalWriteUnsupported(exception)) {
                    // Fall back to a HEAD check; blobs are idempotent, other
                    // keys return 409. The race window is tiny but non-zero.
                    return uploadWithoutCondition(
                            unconditionalRequest, requestBody, kind, key, size, sha256,
                            effectiveContentType, originalFilename(file));
                }
                if (exception.statusCode() == 412 || exception.statusCode() == 409) {
                    if (kind == StorageKeyPolicy.PutKind.BLOB) {
                        return existingBlob(key, size, sha256, effectiveContentType, originalFilename(file));
                    }
                    throw ApiException.conflict("OBJECT_ALREADY_EXISTS", "object key already exists");
                }
                throw storageError(exception);
            }
        } catch (IOException exception) {
            throw ApiException.badGateway("UPLOAD_READ_FAILED", "could not read uploaded file");
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // best effort; the OS will clean its temp directory
                }
            }
        }
    }

    private ObjectUploadResponse uploadWithoutCondition(
            PutObjectRequest request,
            RequestBody body,
            StorageKeyPolicy.PutKind kind,
            String key,
            long size,
            String sha256,
            String contentType,
            String originalFilename) {
        HeadObjectResponse existing = headOrNull(key);
        if (existing != null) {
            if (kind == StorageKeyPolicy.PutKind.BLOB) {
                return toResponse(key, size, sha256, existing.eTag(), existing.versionId(),
                        existing.contentType() == null ? contentType : existing.contentType(),
                        originalFilename);
            }
            throw ApiException.conflict("OBJECT_ALREADY_EXISTS", "object key already exists");
        }
        try {
            PutObjectResponse response = s3Client.putObject(request, body);
            return toResponse(key, size, sha256, response.eTag(), response.versionId(),
                    contentType, originalFilename);
        } catch (S3Exception exception) {
            throw storageError(exception);
        }
    }

    private ObjectUploadResponse existingBlob(
            String key,
            long fallbackSize,
            String sha256,
            String fallbackContentType,
            String originalFilename) {
        HeadObjectResponse head = headOrNull(key);
        if (head == null) {
            throw ApiException.conflict("OBJECT_ALREADY_EXISTS", "object key already exists");
        }
        return toResponse(
                key,
                head.contentLength() == null ? fallbackSize : head.contentLength(),
                sha256,
                head.eTag(),
                head.versionId(),
                head.contentType() == null ? fallbackContentType : head.contentType(),
                originalFilename);
    }

    private HeadObjectResponse headOrNull(String key) {
        try {
            return s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(properties.bucket())
                    .key(key)
                    .build());
        } catch (S3Exception exception) {
            if (exception.statusCode() == 404) {
                return null;
            }
            throw storageError(exception);
        }
    }

    private static boolean isConditionalWriteUnsupported(S3Exception exception) {
        if (exception.statusCode() != 400 && exception.statusCode() != 501) {
            return false;
        }
        return exception.awsErrorDetails() != null
                && "NotImplemented".equals(exception.awsErrorDetails().errorCode());
    }

    private static ObjectUploadResponse toResponse(
            String key,
            long size,
            String sha256,
            String etag,
            String versionId,
            String contentType,
            String originalFilename) {
        return new ObjectUploadResponse(key, size, sha256, etag, versionId, contentType, originalFilename);
    }

    private static String effectiveContentType(MultipartFile file, String contentType) {
        String value = contentType;
        if (value == null || value.isBlank()) {
            value = file.getContentType();
        }
        if (value == null || value.isBlank()) {
            value = "application/octet-stream";
        }
        int parameters = value.indexOf(';');
        if (parameters >= 0) {
            value = value.substring(0, parameters);
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static void validateContentType(StorageKeyPolicy.PutKind kind, String contentType) {
        switch (kind) {
            case EVENT, ANCHOR -> {
                if (!"application/json".equals(contentType)) {
                    throw ApiException.unsupportedMediaType(
                            "UNSUPPORTED_CONTENT_TYPE",
                            "event and anchor objects must be application/json");
                }
            }
            case BLOB -> {
                if (!BlobContentTypes.isAllowed(contentType)) {
                    throw ApiException.unsupportedMediaType(
                            "UNSUPPORTED_CONTENT_TYPE",
                            "blob content type is not allowed");
                }
            }
        }
    }

    private void validateJsonObject(Path file) {
        try (InputStream input = Files.newInputStream(file)) {
            JsonNode node = objectMapper.readTree(input);
            if (node == null || !node.isObject()) {
                throw ApiException.badRequest("MALFORMED_JSON", "event and anchor objects must be JSON objects");
            }
        } catch (JsonProcessingException exception) {
            throw ApiException.badRequest("MALFORMED_JSON", "event and anchor objects must be valid JSON");
        } catch (IOException exception) {
            throw ApiException.badGateway("UPLOAD_READ_FAILED", "could not read uploaded file");
        }
    }

    private static String sha256(Path file) {
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        } catch (IOException exception) {
            throw ApiException.badGateway("UPLOAD_READ_FAILED", "could not read uploaded file");
        }
    }

    private static String originalFilename(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            return "";
        }
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        return name.length() > 255 ? name.substring(0, 255) : name;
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
