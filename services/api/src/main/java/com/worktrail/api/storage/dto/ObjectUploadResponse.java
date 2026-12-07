package com.worktrail.api.storage.dto;

/**
 * Result of a backend-mediated upload. The client stores this metadata in an
 * event; the object itself is never returned to the browser in this response.
 */
public record ObjectUploadResponse(
        String key,
        long size,
        String sha256,
        String etag,
        String versionId,
        String contentType,
        String originalFilename) {
}
