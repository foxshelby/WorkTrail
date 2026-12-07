package com.worktrail.api.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.error.ApiException;
import com.worktrail.api.security.DevicePrincipal;
import com.worktrail.api.storage.dto.ObjectUploadResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObjectUploadServiceTest {

    private static final String VAULT = "vault-upload-test";
    private static final String DEVICE = "dev_0123456789abcdef0123456789abcdef";
    private static final String ULID = "01J00000000000000000000001";
    private static final DevicePrincipal PRINCIPAL = new DevicePrincipal(VAULT, DEVICE, "laptop");

    private final S3Client s3 = mock(S3Client.class);
    private final ObjectUploadService service = service(67108864);

    private ObjectUploadService service(long maxBytes) {
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().eTag("\"etag-1\"").build());
        return new ObjectUploadService(s3, properties(maxBytes), new StorageKeyPolicy(), new ObjectMapper());
    }

    @Test
    void uploadsBlobAndVerifiesContentAddress() {
        byte[] bytes = "evidence".getBytes(StandardCharsets.UTF_8);
        String hash = sha256(bytes);
        String key = "vaults/" + VAULT + "/blobs/" + hash;
        MockMultipartFile file = new MockMultipartFile("file", "note.txt", "text/plain", bytes);

        ObjectUploadResponse response = service.upload(PRINCIPAL, VAULT, key, file, null);

        assertThat(response.key()).isEqualTo(key);
        assertThat(response.sha256()).isEqualTo(hash);
        assertThat(response.size()).isEqualTo(bytes.length);
        assertThat(response.etag()).isEqualTo("\"etag-1\"");
        assertThat(response.originalFilename()).isEqualTo("note.txt");

        ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(captor.capture(), any(RequestBody.class));
        PutObjectRequest request = captor.getValue();
        assertThat(request.key()).isEqualTo(key);
        assertThat(request.contentType()).isEqualTo("text/plain");
        assertThat(request.contentLength()).isEqualTo(bytes.length);
        assertThat(request.ifNoneMatch()).isEqualTo("*");
        assertThat(request.metadata()).containsEntry("sha256", hash);
    }

    @Test
    void rejectsBlobKeyThatDoesNotMatchBytes() {
        byte[] bytes = "evidence".getBytes(StandardCharsets.UTF_8);
        String key = "vaults/" + VAULT + "/blobs/" + "0".repeat(64);
        MockMultipartFile file = new MockMultipartFile("file", "note.txt", "text/plain", bytes);

        assertThatThrownBy(() -> service.upload(PRINCIPAL, VAULT, key, file, null))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.code()).isEqualTo("BLOB_HASH_MISMATCH");
                    assertThat(exception.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    void rejectsEventThatIsNotJsonObject() {
        String key = "vaults/" + VAULT + "/devices/" + DEVICE + "/events/" + ULID + ".json";
        MockMultipartFile file = new MockMultipartFile(
                "file", "event.json", "application/json", "[1,2,3]".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.upload(PRINCIPAL, VAULT, key, file, null))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.code()).isEqualTo("MALFORMED_JSON");
                    assertThat(exception.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    void acceptsJsonEventObject() {
        String key = "vaults/" + VAULT + "/devices/" + DEVICE + "/events/" + ULID + ".json";
        MockMultipartFile file = new MockMultipartFile(
                "file", "event.json", "application/json", "{\"seq\":1}".getBytes(StandardCharsets.UTF_8));

        ObjectUploadResponse response = service.upload(PRINCIPAL, VAULT, key, file, "application/json; charset=utf-8");

        assertThat(response.contentType()).isEqualTo("application/json");
        assertThat(response.sha256()).isNull();
    }

    @Test
    void fallsBackWhenOssRejectsConditionalWrite() {
        S3Client client = mock(S3Client.class);
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(s3Error(400, "NotImplemented"))
                .thenReturn(PutObjectResponse.builder().eTag("\"etag-2\"").build());
        when(client.headObject(any(HeadObjectRequest.class))).thenThrow(s3Error(404, "NoSuchKey"));
        ObjectUploadService fallbackService = new ObjectUploadService(
                client, properties(67108864), new StorageKeyPolicy(), new ObjectMapper());

        String key = "vaults/" + VAULT + "/devices/" + DEVICE + "/events/" + ULID + ".json";
        MockMultipartFile file = new MockMultipartFile(
                "file", "event.json", "application/json", "{\"seq\":1}".getBytes(StandardCharsets.UTF_8));

        ObjectUploadResponse response = fallbackService.upload(PRINCIPAL, VAULT, key, file, null);

        assertThat(response.etag()).isEqualTo("\"etag-2\"");
        verify(client, times(2)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void skipsConditionalWriteWhenConfiguredForOss() {
        S3Client client = mock(S3Client.class);
        when(client.headObject(any(HeadObjectRequest.class))).thenThrow(s3Error(404, "NoSuchKey"));
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().eTag("\"etag-3\"").build());
        ObjectUploadService ossService = new ObjectUploadService(
                client, properties(67108864, false), new StorageKeyPolicy(), new ObjectMapper());

        String key = "vaults/" + VAULT + "/devices/" + DEVICE + "/events/" + ULID + ".json";
        MockMultipartFile file = new MockMultipartFile(
                "file", "event.json", "application/json", "{\"seq\":1}".getBytes(StandardCharsets.UTF_8));

        ObjectUploadResponse response = ossService.upload(PRINCIPAL, VAULT, key, file, null);

        assertThat(response.etag()).isEqualTo("\"etag-3\"");
        ArgumentCaptor<PutObjectRequest> captured = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client, times(1)).putObject(captured.capture(), any(RequestBody.class));
        assertThat(captured.getValue().ifNoneMatch()).isNull();
        verify(client, times(1)).headObject(any(HeadObjectRequest.class));
    }

    @Test
    void rejectsOversizedUploadBeforeCallingStorage() {
        ObjectUploadService limited = service(4);
        String key = "vaults/" + VAULT + "/blobs/" + sha256("too long".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile file = new MockMultipartFile(
                "file", "note.txt", "text/plain", "too long".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> limited.upload(PRINCIPAL, VAULT, key, file, null))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.status()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE));
    }

    @Test
    void acceptsMarkdownAndJsonBlobs() {
        for (String type : new String[]{"text/markdown", "application/json", "text/x-yaml"}) {
            byte[] bytes = ("type:" + type).getBytes(StandardCharsets.UTF_8);
            String key = "vaults/" + VAULT + "/blobs/" + sha256(bytes);
            MockMultipartFile file = new MockMultipartFile("file", "note.txt", type, bytes);
            ObjectUploadResponse response = service.upload(PRINCIPAL, VAULT, key, file, null);
            assertThat(response.contentType()).isEqualTo(type);
        }
    }

    @Test
    void rejectsDisallowedBlobContentType() {
        byte[] bytes = "html".getBytes(StandardCharsets.UTF_8);
        String key = "vaults/" + VAULT + "/blobs/" + sha256(bytes);
        MockMultipartFile file = new MockMultipartFile("file", "page.html", "text/html", bytes);

        assertThatThrownBy(() -> service.upload(PRINCIPAL, VAULT, key, file, null))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.code()).isEqualTo("UNSUPPORTED_CONTENT_TYPE");
                    assertThat(exception.status()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
                });
    }

    private static StorageProperties properties(long maxBytes) {
        return properties(maxBytes, true);
    }

    private static StorageProperties properties(long maxBytes, boolean conditionalWrite) {
        return new StorageProperties(
                "http://localhost:9000",
                "http://localhost:9000",
                "us-east-1",
                "worktrail-evidence",
                "access",
                "secret",
                true,
                false,
                Duration.ofMinutes(5),
                maxBytes,
                conditionalWrite);
    }

    private static S3Exception s3Error(int status, String code) {
        return (S3Exception) S3Exception.builder()
                .statusCode(status)
                .message(code)
                .awsErrorDetails(AwsErrorDetails.builder()
                        .errorCode(code)
                        .errorMessage(code)
                        .serviceName("s3")
                        .build())
                .build();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
