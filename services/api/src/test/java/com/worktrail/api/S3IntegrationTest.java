package com.worktrail.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.worktrail.api.events.EventEnvelope;
import com.worktrail.api.events.EventHash;
import com.worktrail.api.events.EventVerificationRequest;
import com.worktrail.api.events.VerificationResult;
import com.worktrail.api.storage.dto.ObjectListResponse;
import com.worktrail.api.storage.dto.ObjectMetadata;
import com.worktrail.api.storage.dto.PresignOperation;
import com.worktrail.api.storage.dto.PresignRequest;
import com.worktrail.api.storage.dto.PresignResponse;
import com.worktrail.api.web.dto.PairingResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack smoke test against a real MinIO. Opt-in because it needs Docker:
 *
 * <pre>WORKTRAIL_S3_IT=true ./mvnw test -Dtest=S3IntegrationTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "WORKTRAIL_S3_IT", matches = "true")
class S3IntegrationTest {

    private static final String VAULT = "vault-it";
    private static final String BUCKET = "worktrail-test";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * Started only when the opt-in flag is present, so a normal test run never touches Docker
     * (the Testcontainers JUnit extension would otherwise pull Ryuk even for a disabled test).
     */
    static final GenericContainer<?> MINIO = startMinio();

    private static GenericContainer<?> startMinio() {
        if (!"true".equals(System.getenv("WORKTRAIL_S3_IT"))) {
            return null;
        }
        return new GenericContainer<>("minio/minio:RELEASE.2024-01-16T16-07-38Z")
                .withExposedPorts(9000)
                .withEnv("MINIO_ROOT_USER", "minioadmin")
                .withEnv("MINIO_ROOT_PASSWORD", "minioadmin")
                .withCommand("server /data")
                .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000))
                .withStartupTimeout(java.time.Duration.ofMinutes(2));
    }

    @DynamicPropertySource
    static void storageProperties(DynamicPropertyRegistry registry) {
        if (MINIO == null) {
            return;
        }
        String endpoint = "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000);
        registry.add("worktrail.storage.endpoint", () -> endpoint);
        registry.add("worktrail.storage.public-endpoint", () -> endpoint);
        registry.add("worktrail.storage.region", () -> "us-east-1");
        registry.add("worktrail.storage.bucket", () -> BUCKET);
        registry.add("worktrail.storage.access-key", () -> "minioadmin");
        registry.add("worktrail.storage.secret-key", () -> "minioadmin");
        registry.add("worktrail.storage.path-style", () -> true);
        registry.add("worktrail.storage.chunked-encoding", () -> false);
    }

    @Autowired
    private TestRestTemplate rest;

    private static S3Client adminClient;

    @BeforeAll
    static void createBucket() {
        adminClient = S3Client.builder()
                .endpointOverride(URI.create("http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000)))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create("minioadmin", "minioadmin")))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
        try {
            adminClient.createBucket(builder -> builder.bucket(BUCKET));
        } catch (S3Exception exception) {
            if (exception.statusCode() != 409) {
                throw exception;
            }
        }
    }

    @AfterAll
    static void closeClient() {
        if (adminClient != null) {
            adminClient.close();
        }
    }

    @Test
    void pairsPresignsUploadsListsAndVerifies() throws Exception {
        PairingResponse pairing = rest.postForObject("/api/v1/pair",
                Map.of("vaultId", VAULT, "deviceName", "integration-test", "pairingCode", "dev-pairing-code"),
                PairingResponse.class);
        assertNotNull(pairing);
        assertTrue(pairing.deviceId().matches("^dev_[0-9a-f]{32}$"));

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(pairing.token());

        String eventId = "01J" + "0".repeat(23);
        String eventKey = "vaults/" + VAULT + "/devices/" + pairing.deviceId() + "/events/" + eventId + ".json";

        PresignRequest presignRequest = new PresignRequest(
                PresignOperation.PUT, eventKey, "application/json", 32L);
        ResponseEntity<PresignResponse> presigned = rest.exchange(
                "/api/v1/vaults/" + VAULT + "/presign",
                HttpMethod.POST,
                new HttpEntity<>(presignRequest, headers),
                PresignResponse.class);
        assertEquals(200, presigned.getStatusCode().value());
        assertNotNull(presigned.getBody());

        HttpRequest put = HttpRequest.newBuilder(URI.create(presigned.getBody().url()))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"hello\":\"world\"}"))
                .build();
        HttpResponse<String> putResponse = HttpClient.newHttpClient().send(put, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, putResponse.statusCode(), putResponse.body());

        ResponseEntity<ObjectListResponse> listed = rest.exchange(
                "/api/v1/vaults/" + VAULT + "/objects?prefix=devices/" + pairing.deviceId() + "/events/",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                ObjectListResponse.class);
        assertEquals(200, listed.getStatusCode().value());
        assertTrue(listed.getBody().items().stream().anyMatch(item -> eventKey.equals(item.key())));

        ResponseEntity<ObjectMetadata> metadata = rest.exchange(
                "/api/v1/vaults/" + VAULT + "/objects/metadata?key=" + eventKey,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                ObjectMetadata.class);
        assertEquals(200, metadata.getStatusCode().value());
        assertEquals(eventKey, metadata.getBody().key());

        Instant occurred = Instant.parse("2026-12-06T15:00:00Z");
        EventEnvelope draft = new EventEnvelope(
                eventId, VAULT, pairing.deviceId(), 1, "NOTE_ADDED",
                occurred, occurred, "integration-test",
                MAPPER.readTree("{\"note\":\"uploaded\"}"),
                EventHash.GENESIS_PREV_HASH, "0".repeat(64));
        EventEnvelope event = new EventEnvelope(
                draft.eventId(), draft.vaultId(), draft.deviceId(), draft.seq(), draft.type(),
                draft.occurredAt(), draft.recordedAt(), draft.actor(), draft.payload(),
                draft.prevHash(), EventHash.compute(draft));

        ResponseEntity<VerificationResult> verified = rest.exchange(
                "/api/v1/vaults/" + VAULT + "/events/verify",
                HttpMethod.POST,
                new HttpEntity<>(new EventVerificationRequest(List.of(event)), headers),
                VerificationResult.class);
        assertEquals(200, verified.getStatusCode().value());
        assertTrue(verified.getBody().valid());
        assertEquals(1, verified.getBody().eventCount());
    }
}
