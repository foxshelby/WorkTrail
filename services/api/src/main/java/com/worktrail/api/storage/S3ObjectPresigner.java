package com.worktrail.api.storage;

import com.worktrail.api.config.StorageProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class S3ObjectPresigner implements ObjectPresigner {

    private final S3Presigner presigner;
    private final StorageProperties properties;

    public S3ObjectPresigner(S3Presigner presigner, StorageProperties properties) {
        this.presigner = presigner;
        this.properties = properties;
    }

    @Override
    public PresignedUrl presignPut(String key, String contentType, Duration ttl) {
        PutObjectRequest putObject = PutObjectRequest.builder()
                .bucket(properties.bucket())
                .key(key)
                .contentType(contentType)
                .build();
        PutObjectPresignRequest request = PutObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .putObjectRequest(putObject)
                .build();
        PresignedPutObjectRequest presigned = presigner.presignPutObject(request);
        return new PresignedUrl(
                presigned.url().toString(),
                browserHeaders(presigned.signedHeaders()),
                Instant.now().plus(ttl));
    }

    @Override
    public PresignedUrl presignGet(String key, Duration ttl) {
        return presignGet(key, null, ttl);
    }

    @Override
    public PresignedUrl presignGet(String key, String filename, Duration ttl) {
        GetObjectRequest.Builder getObject = GetObjectRequest.builder()
                .bucket(properties.bucket())
                .key(key);
        if (filename != null && !filename.isBlank()) {
            getObject.responseContentDisposition(contentDisposition(filename));
        }
        GetObjectPresignRequest request = GetObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .getObjectRequest(getObject.build())
                .build();
        PresignedGetObjectRequest presigned = presigner.presignGetObject(request);
        return new PresignedUrl(
                presigned.url().toString(),
                browserHeaders(presigned.signedHeaders()),
                Instant.now().plus(ttl));
    }

    static String contentDisposition(String filename) {
        String raw = filename == null ? "" : filename.trim();
        String ascii = raw.replaceAll("[\\r\\n\"]", "_")
                .replaceAll("[^\\x20-\\x7E]", "_");
        if (ascii.isBlank()) ascii = "download";
        String encoded = URLEncoder.encode(raw, StandardCharsets.UTF_8).replace("+", "%20");
        return "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }

    /**
     * Only headers a browser is allowed to set at fetch() time are returned.
     * Host and content-length are transport-owned and must not be forwarded.
     */
    private static Map<String, String> browserHeaders(Map<String, List<String>> signedHeaders) {
        if (signedHeaders == null || signedHeaders.isEmpty()) {
            return Map.of();
        }
        Map<String, String> headers = new LinkedHashMap<>();
        signedHeaders.forEach((name, values) -> {
            String lower = name.toLowerCase();
            if ("host".equals(lower) || "content-length".equals(lower) || "expect".equals(lower)) {
                return;
            }
            headers.put(name, String.join(",", values));
        });
        return Collections.unmodifiableMap(headers);
    }
}
