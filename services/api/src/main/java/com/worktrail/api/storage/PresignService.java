package com.worktrail.api.storage;

import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.domain.VaultIds;
import com.worktrail.api.error.ApiException;
import com.worktrail.api.security.DevicePrincipal;
import com.worktrail.api.storage.dto.PresignOperation;
import com.worktrail.api.storage.dto.PresignRequest;
import com.worktrail.api.storage.dto.PresignResponse;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Set;

@Service
public class PresignService {

    private static final Set<String> BLOB_CONTENT_TYPES = Set.of(
            "application/octet-stream",
            "application/pdf",
            "application/zip",
            "image/png",
            "image/jpeg",
            "image/webp",
            "text/plain",
            "text/csv",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation");

    private final StorageProperties properties;
    private final StorageKeyPolicy keyPolicy;
    private final ObjectPresigner presigner;

    public PresignService(
            StorageProperties properties,
            StorageKeyPolicy keyPolicy,
            ObjectPresigner presigner) {
        this.properties = properties;
        this.keyPolicy = keyPolicy;
        this.presigner = presigner;
    }

    public PresignResponse presign(DevicePrincipal principal, String vaultId, PresignRequest request) {
        if (principal == null) {
            throw ApiException.unauthorized("UNAUTHORIZED", "a paired device token is required");
        }
        VaultIds.requireValid(vaultId);
        VaultIds.requireMatch(principal.vaultId(), vaultId);
        if (request.operation() == null) {
            throw ApiException.badRequest("OPERATION_REQUIRED", "operation must be PUT or GET");
        }
        return switch (request.operation()) {
            case PUT -> presignPut(principal, vaultId, request);
            case GET -> presignGet(vaultId, request);
        };
    }

    private PresignResponse presignPut(DevicePrincipal principal, String vaultId, PresignRequest request) {
        StorageKeyPolicy.PutKind kind = keyPolicy.classifyPut(vaultId, principal.deviceId(), request.key());

        if (request.sizeBytes() == null) {
            throw ApiException.badRequest("SIZE_REQUIRED", "sizeBytes is required for PUT");
        }
        if (request.sizeBytes() > properties.maxSinglePutBytes()) {
            throw ApiException.payloadTooLarge(
                    "OBJECT_TOO_LARGE",
                    "single PUT is limited to " + properties.maxSinglePutBytes() + " bytes; use multipart for larger files");
        }

        String contentType = requireContentType(request.contentType());
        switch (kind) {
            case EVENT, ANCHOR -> {
                if (!"application/json".equalsIgnoreCase(contentType)) {
                    throw ApiException.unsupportedMediaType(
                            "UNSUPPORTED_CONTENT_TYPE",
                            "event and anchor objects must be application/json");
                }
            }
            case BLOB -> {
                if (!BLOB_CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
                    throw ApiException.unsupportedMediaType(
                            "UNSUPPORTED_CONTENT_TYPE",
                            "blob content type is not allowed");
                }
            }
        }

        ObjectPresigner.PresignedUrl signed =
                presigner.presignPut(request.key(), contentType, properties.presignTtl());
        return new PresignResponse(signed.url(), "PUT", request.key(), signed.headers(), signed.expiresAt());
    }

    private PresignResponse presignGet(String vaultId, PresignRequest request) {
        keyPolicy.validateGet(vaultId, request.key());
        ObjectPresigner.PresignedUrl signed =
                presigner.presignGet(request.key(), properties.presignTtl());
        return new PresignResponse(signed.url(), "GET", request.key(), signed.headers(), signed.expiresAt());
    }

    private static String requireContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            throw ApiException.badRequest("CONTENT_TYPE_REQUIRED", "contentType is required for PUT");
        }
        return contentType.trim();
    }
}
