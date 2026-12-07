package com.worktrail.api.storage;

import com.worktrail.api.config.StorageProperties;
import com.worktrail.api.error.ApiException;
import com.worktrail.api.security.DevicePrincipal;
import com.worktrail.api.storage.dto.PresignOperation;
import com.worktrail.api.storage.dto.PresignRequest;
import com.worktrail.api.storage.dto.PresignResponse;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PresignServiceTest {

    private static final String VAULT = "vault-a";
    private static final String DEVICE = "dev_" + "a".repeat(32);
    private static final String ULID = "01J" + "0".repeat(23);
    private static final String EVENT_KEY = "vaults/" + VAULT + "/devices/" + DEVICE + "/events/" + ULID + ".json";
    private static final String BLOB_KEY = "vaults/" + VAULT + "/blobs/" + "d".repeat(64);
    private static final DevicePrincipal PRINCIPAL = new DevicePrincipal(VAULT, DEVICE, "test");

    private static final StorageProperties PROPERTIES = new StorageProperties(
            "http://localhost:9000",
            "http://localhost:9000",
            "us-east-1",
            "worktrail-test",
            "test-access",
            "test-secret",
            true,
            false,
            Duration.ofMinutes(5),
            64L * 1024 * 1024,
            true);

    private static final ObjectPresigner PRESIGNER = new ObjectPresigner() {
        @Override
        public PresignedUrl presignPut(String key, String contentType, Duration ttl) {
            return new PresignedUrl("http://signed.example/" + key + "?put=1",
                    Map.of("Content-Type", contentType), Instant.now().plus(ttl));
        }

        @Override
        public PresignedUrl presignGet(String key, Duration ttl) {
            return new PresignedUrl("http://signed.example/" + key + "?get=1",
                    Map.of(), Instant.now().plus(ttl));
        }
    };

    private final PresignService service = new PresignService(PROPERTIES, new StorageKeyPolicy(), PRESIGNER);

    @Test
    void presignsPutForEvent() {
        PresignResponse response = service.presign(PRINCIPAL, VAULT, new PresignRequest(
                PresignOperation.PUT, EVENT_KEY, "application/json", 128L));

        assertEquals("PUT", response.method());
        assertEquals(EVENT_KEY, response.key());
        assertEquals("application/json", response.headers().get("Content-Type"));
    }

    @Test
    void presignsGetForEvent() {
        PresignResponse response = service.presign(PRINCIPAL, VAULT, new PresignRequest(
                PresignOperation.GET, EVENT_KEY, null, null));

        assertEquals("GET", response.method());
    }

    @Test
    void rejectsEventWithNonJsonContentType() {
        ApiException exception = assertThrows(ApiException.class, () -> service.presign(PRINCIPAL, VAULT,
                new PresignRequest(PresignOperation.PUT, EVENT_KEY, "text/plain", 128L)));

        assertEquals("UNSUPPORTED_CONTENT_TYPE", exception.code());
    }

    @Test
    void allowsPdfBlobButRejectsExecutableBlob() {
        assertEquals("PUT", service.presign(PRINCIPAL, VAULT,
                new PresignRequest(PresignOperation.PUT, BLOB_KEY, "application/pdf", 128L)).method());

        ApiException exception = assertThrows(ApiException.class, () -> service.presign(PRINCIPAL, VAULT,
                new PresignRequest(PresignOperation.PUT, BLOB_KEY, "application/x-msdownload", 128L)));
        assertEquals("UNSUPPORTED_CONTENT_TYPE", exception.code());
    }

    @Test
    void rejectsOversizedSinglePut() {
        ApiException exception = assertThrows(ApiException.class, () -> service.presign(PRINCIPAL, VAULT,
                new PresignRequest(PresignOperation.PUT, BLOB_KEY, "application/pdf", 64L * 1024 * 1024 + 1)));

        assertEquals("OBJECT_TOO_LARGE", exception.code());
    }

    @Test
    void requiresSizeForPut() {
        ApiException exception = assertThrows(ApiException.class, () -> service.presign(PRINCIPAL, VAULT,
                new PresignRequest(PresignOperation.PUT, EVENT_KEY, "application/json", null)));

        assertEquals("SIZE_REQUIRED", exception.code());
    }

    @Test
    void rejectsTokenForAnotherVault() {
        ApiException exception = assertThrows(ApiException.class, () -> service.presign(PRINCIPAL, "vault-b",
                new PresignRequest(PresignOperation.PUT, EVENT_KEY, "application/json", 128L)));

        assertEquals("VAULT_MISMATCH", exception.code());
    }

    @Test
    void rejectsGetOutsideVault() {
        ApiException exception = assertThrows(ApiException.class, () -> service.presign(PRINCIPAL, VAULT,
                new PresignRequest(PresignOperation.GET, "other/vault/secret.txt", null, null)));

        assertEquals("KEY_OUTSIDE_VAULT", exception.code());
    }

    @Test
    void rejectsMissingPrincipal() {
        ApiException exception = assertThrows(ApiException.class, () -> service.presign(null, VAULT,
                new PresignRequest(PresignOperation.GET, EVENT_KEY, null, null)));

        assertEquals("UNAUTHORIZED", exception.code());
    }
}
