package com.worktrail.api.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.error.ApiException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProjectSnapshotServiceTest {

    private static final String VAULT = "vault-demo";
    private static final String PROJECT = "p1";

    private final S3Client s3 = mock(S3Client.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ProjectSnapshotService service = new ProjectSnapshotService(s3, properties(), mapper);

    @Test
    void savesFirstSnapshotWithoutBaseVersion() throws Exception {
        when(s3.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder().isTruncated(false).build());
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().eTag("\"etag\"").build());
        JsonNode project = mapper.readTree("{\"id\":\"p1\",\"tasks\":[],\"agreements\":[]}");

        ProjectSnapshot saved = service.save(VAULT, PROJECT, null, project);

        assertThat(saved.projectId()).isEqualTo(PROJECT);
        assertThat(saved.version()).startsWith("vaults/" + VAULT + "/projects/" + PROJECT + "/snapshots/");
        assertThat(saved.version()).endsWith(".json");

        ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(captor.capture(), any(RequestBody.class));
        assertThat(captor.getValue().contentType()).isEqualTo("application/json");
        assertThat(captor.getValue().key()).isEqualTo(saved.version());
    }

    @Test
    void requiresBaseVersionWhenSnapshotExists() throws Exception {
        stubExisting("v1.json", "{\"id\":\"p1\"}");

        assertThatThrownBy(() -> service.save(VAULT, PROJECT, null, mapper.readTree("{\"id\":\"p1\"}")))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.code()).isEqualTo("VERSION_REQUIRED");
                });
    }

    @Test
    void rejectsStaleBaseVersion() throws Exception {
        stubExisting("v1.json", "{\"id\":\"p1\"}");

        assertThatThrownBy(() -> service.save(VAULT, PROJECT, "v-old", mapper.readTree("{\"id\":\"p1\"}")))
                .isInstanceOf(ApiException.class)
                .satisfies(exception -> {
                    ApiException api = (ApiException) exception;
                    assertThat(api.code()).isEqualTo("VERSION_CONFLICT");
                });
    }

    @Test
    void readsLatestSnapshot() throws Exception {
        stubExisting("v1.json", "{\"id\":\"p1\",\"tasks\":[{\"id\":\"T-1\"}]}");

        ProjectSnapshot latest = service.latest(VAULT, PROJECT).orElseThrow();

        assertThat(latest.version()).isEqualTo("v1.json");
        assertThat(latest.project().get("tasks").get(0).get("id").asText()).isEqualTo("T-1");
    }

    private void stubExisting(String key, String json) {
        when(s3.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder()
                        .contents(S3Object.builder().key(key).size((long) json.length()).build())
                        .isTruncated(false)
                        .build());
        when(s3.getObjectAsBytes(any(GetObjectRequest.class)))
                .thenReturn(ResponseBytes.fromByteArray(
                        GetObjectResponse.builder().lastModified(Instant.parse("2026-12-07T00:00:00Z")).build(),
                        json.getBytes(StandardCharsets.UTF_8)));
    }

    private static StorageProperties properties() {
        return new StorageProperties(
                "http://localhost:4568",
                "http://localhost:4568",
                "us-east-1",
                "worktrail-evidence",
                "S3RVER",
                "S3RVER",
                true,
                false,
                Duration.ofMinutes(5),
                64L * 1024 * 1024,
                false);
    }
}
