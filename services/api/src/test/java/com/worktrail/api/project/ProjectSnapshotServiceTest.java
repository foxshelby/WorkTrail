package com.worktrail.api.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.worktrail.api.config.StorageProperties;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProjectSnapshotServiceTest {

    private static final String VAULT = "vault-demo";

    private final S3Client s3 = mock(S3Client.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ProjectSnapshotService service = new ProjectSnapshotService(s3, properties(), mapper);

    @Test
    void listsLatestSnapshotForEachProject() throws Exception {
        String p1Old = "vaults/" + VAULT + "/projects/p1/snapshots/20260101000000000-old.json";
        String p1New = "vaults/" + VAULT + "/projects/p1/snapshots/20260102000000000-new.json";
        String p2 = "vaults/" + VAULT + "/projects/p2/snapshots/20260103000000000-only.json";
        Map<String, String> bodies = Map.of(
                p1Old, "{\"id\":\"p1\",\"tasks\":[\"old\"]}",
                p1New, "{\"id\":\"p1\",\"tasks\":[\"new\"]}",
                p2, "{\"id\":\"p2\",\"tasks\":[]}");

        when(s3.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder()
                        .contents(
                                S3Object.builder().key(p1Old).build(),
                                S3Object.builder().key(p1New).build(),
                                S3Object.builder().key(p2).build())
                        .isTruncated(false)
                        .build());
        when(s3.getObjectAsBytes(any(GetObjectRequest.class))).thenAnswer(invocation -> {
            GetObjectRequest request = invocation.getArgument(0);
            return ResponseBytes.fromByteArray(
                    GetObjectResponse.builder()
                            .lastModified(Instant.parse("2026-01-01T00:00:00Z"))
                            .build(),
                    bodies.get(request.key()).getBytes(StandardCharsets.UTF_8));
        });

        List<ProjectSnapshot> all = service.listLatest(VAULT);

        assertThat(all).extracting(ProjectSnapshot::projectId)
                .containsExactlyInAnyOrder("p1", "p2");
        ProjectSnapshot first = all.stream().filter(s -> s.projectId().equals("p1")).findFirst().orElseThrow();
        assertThat(first.version()).isEqualTo(p1New);
        assertThat(first.project().get("tasks").get(0).asText()).isEqualTo("new");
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
