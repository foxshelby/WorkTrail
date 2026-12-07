package com.worktrail.api.storage;

import com.worktrail.api.domain.VaultIds;
import com.worktrail.api.error.ApiException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * Central allow-list for object keys.
 *
 * <p>Uploads are append-only by convention: event files are one ULID per file,
 * blobs are addressed by their SHA-256, and anchors are one file per device per
 * day. Nothing is ever overwritten in place. The API cannot inspect bytes
 * before a presigned PUT, but it can make the key space safe.</p>
 */
@Component
public class StorageKeyPolicy {

    public enum PutKind {
        EVENT,
        ANCHOR,
        BLOB
    }

    private static final Pattern DEVICE_ID = Pattern.compile("^dev_[0-9a-f]{32}$");
    private static final Pattern ULID = Pattern.compile("^[0-7][0-9A-HJKMNP-TV-Z]{25}$");
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final int MAX_KEY_LENGTH = 512;
    private static final int MAX_PREFIX_LENGTH = 256;

    public String vaultPrefix(String vaultId) {
        VaultIds.requireValid(vaultId);
        return "vaults/" + vaultId + "/";
    }

    public PutKind classifyPut(String vaultId, String deviceId, String key) {
        requireDeviceId(deviceId);
        validateShape(vaultId, key);
        String relative = key.substring(vaultPrefix(vaultId).length());

        if (relative.startsWith("devices/")) {
            String[] parts = relative.split("/", -1);
            if (parts.length != 4 || !"events".equals(parts[2]) || !DEVICE_ID.matcher(parts[1]).matches()) {
                throw invalidKey();
            }
            if (!deviceId.equals(parts[1])) {
                throw ApiException.forbidden("DEVICE_KEY_MISMATCH", "token cannot write another device's events");
            }
            String fileName = parts[3];
            if (!fileName.endsWith(".json") || !ULID.matcher(fileName.substring(0, fileName.length() - 5)).matches()) {
                throw invalidKey();
            }
            return PutKind.EVENT;
        }

        if (relative.startsWith("anchors/")) {
            String[] parts = relative.split("/", -1);
            if (parts.length != 3 || !DATE.matcher(parts[1]).matches()) {
                throw invalidKey();
            }
            try {
                LocalDate.parse(parts[1]);
            } catch (DateTimeParseException exception) {
                throw invalidKey();
            }
            String fileName = parts[2];
            if (!fileName.endsWith(".json")) {
                throw invalidKey();
            }
            String anchorDevice = fileName.substring(0, fileName.length() - 5);
            if (!DEVICE_ID.matcher(anchorDevice).matches()) {
                throw invalidKey();
            }
            if (!deviceId.equals(anchorDevice)) {
                throw ApiException.forbidden("DEVICE_KEY_MISMATCH", "token cannot write another device's anchor");
            }
            return PutKind.ANCHOR;
        }

        if (relative.startsWith("blobs/")) {
            String[] parts = relative.split("/", -1);
            if (parts.length != 2 || !SHA256.matcher(parts[1]).matches()) {
                throw invalidKey();
            }
            return PutKind.BLOB;
        }

        throw invalidKey();
    }

    public void validateGet(String vaultId, String key) {
        validateShape(vaultId, key);
    }

    /**
     * Builds the S3 prefix for a listing request. An empty client prefix means
     * "everything in this vault"; a supplied prefix is relative to the vault
     * root, never an absolute S3 key.
     */
    public String listPrefix(String vaultId, String prefix) {
        String base = vaultPrefix(vaultId);
        if (prefix == null || prefix.isBlank()) {
            return base;
        }
        String relative = prefix.trim();
        while (relative.startsWith("/")) {
            relative = relative.substring(1);
        }
        if (relative.length() > MAX_PREFIX_LENGTH
                || relative.contains("..")
                || relative.contains("//")
                || relative.contains("\\")
                || containsControlCharacter(relative)) {
            throw invalidKey();
        }
        return base + relative;
    }

    private void validateShape(String vaultId, String key) {
        String prefix = vaultPrefix(vaultId);
        if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw invalidKey();
        }
        if (!key.startsWith(prefix)) {
            throw ApiException.forbidden("KEY_OUTSIDE_VAULT", "key must live under this vault");
        }
        if (key.endsWith("/")
                || key.contains("..")
                || key.contains("//")
                || key.contains("\\")
                || containsControlCharacter(key)) {
            throw invalidKey();
        }
    }

    private static void requireDeviceId(String deviceId) {
        if (deviceId == null || !DEVICE_ID.matcher(deviceId).matches()) {
            throw ApiException.badRequest("INVALID_DEVICE_ID", "deviceId is not in the expected format");
        }
    }

    private static boolean containsControlCharacter(String value) {
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character < 0x20 || character == 0x7f) {
                return true;
            }
        }
        return false;
    }

    private static ApiException invalidKey() {
        return ApiException.badRequest(
                "INVALID_KEY",
                "key must be one of devices/{deviceId}/events/{ulid}.json, anchors/{yyyy-MM-dd}/{deviceId}.json, or blobs/{sha256}");
    }
}
