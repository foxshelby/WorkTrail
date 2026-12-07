package com.worktrail.api.storage;

import com.worktrail.api.error.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StorageKeyPolicyTest {

    private static final String VAULT = "vault-a";
    private static final String DEVICE = "dev_" + "a".repeat(32);
    private static final String OTHER_DEVICE = "dev_" + "b".repeat(32);
    private static final String ULID = "01J" + "0".repeat(23);
    private static final String SHA = "c".repeat(64);

    private final StorageKeyPolicy policy = new StorageKeyPolicy();

    @Test
    void classifiesValidEventAnchorAndBlobKeys() {
        assertEquals(StorageKeyPolicy.PutKind.EVENT,
                policy.classifyPut(VAULT, DEVICE,
                        "vaults/" + VAULT + "/devices/" + DEVICE + "/events/" + ULID + ".json"));
        assertEquals(StorageKeyPolicy.PutKind.ANCHOR,
                policy.classifyPut(VAULT, DEVICE,
                        "vaults/" + VAULT + "/anchors/2026-12-06/" + DEVICE + ".json"));
        assertEquals(StorageKeyPolicy.PutKind.BLOB,
                policy.classifyPut(VAULT, DEVICE,
                        "vaults/" + VAULT + "/blobs/" + SHA));
    }

    @Test
    void rejectsAnotherDevicesEventKey() {
        ApiException exception = assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE,
                "vaults/" + VAULT + "/devices/" + OTHER_DEVICE + "/events/" + ULID + ".json"));
        assertEquals("DEVICE_KEY_MISMATCH", exception.code());
    }

    @Test
    void rejectsTraversalAndKeysOutsideVault() {
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE, "vaults/" + VAULT + "/../other/blobs/" + SHA));
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE, "vaults/other/blobs/" + SHA));
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE, "vaults/" + VAULT + "/blobs/../" + SHA));
    }

    @Test
    void rejectsMalformedKeys() {
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE, "vaults/" + VAULT + "/devices/" + DEVICE + "/events/not-a-ulid.json"));
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE, "vaults/" + VAULT + "/blobs/" + SHA.toUpperCase()));
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE, "vaults/" + VAULT + "/anchors/2026-13-40/" + DEVICE + ".json"));
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, DEVICE, "vaults/" + VAULT + "/other/" + SHA));
    }

    @Test
    void buildsListingPrefixesRelativeToVault() {
        assertEquals("vaults/" + VAULT + "/", policy.listPrefix(VAULT, null));
        assertEquals("vaults/" + VAULT + "/", policy.listPrefix(VAULT, "  "));
        assertEquals("vaults/" + VAULT + "/devices/", policy.listPrefix(VAULT, "/devices/"));
        assertThrows(ApiException.class, () -> policy.listPrefix(VAULT, "../"));
        assertThrows(ApiException.class, () -> policy.listPrefix(VAULT, "devices//"));
    }

    @Test
    void rejectsInvalidDeviceId() {
        assertThrows(ApiException.class, () -> policy.classifyPut(
                VAULT, "dev_short", "vaults/" + VAULT + "/blobs/" + SHA));
    }
}
