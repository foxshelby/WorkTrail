package com.worktrail.api.storage;

import java.util.Locale;
import java.util.Set;

/**
 * Content types that may be stored as immutable evidence blobs. The list is
 * deliberately small; add new types only after deciding how they are rendered
 * and whether they can contain active content (HTML, SVG, scripts).
 */
public final class BlobContentTypes {

    private static final Set<String> ALLOWED = Set.of(
            "application/octet-stream",
            "application/pdf",
            "application/zip",
            "image/png",
            "image/jpeg",
            "image/webp",
            "text/plain",
            "text/csv",
            "text/markdown",
            "text/x-markdown",
            "text/xml",
            "text/yaml",
            "text/x-yaml",
            "text/log",
            "application/json",
            "application/xml",
            "application/yaml",
            "application/x-yaml",
            "application/rtf",
            "application/vnd.rar",
            "application/x-7z-compressed",
            "application/gzip",
            "application/x-tar",
            "application/x-gzip",
            "image/gif",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation");

    private BlobContentTypes() {
    }

    public static boolean isAllowed(String contentType) {
        return contentType != null && ALLOWED.contains(contentType.toLowerCase(Locale.ROOT));
    }
}
