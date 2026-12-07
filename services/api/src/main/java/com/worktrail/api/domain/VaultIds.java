package com.worktrail.api.domain;

import com.worktrail.api.error.ApiException;

import java.util.regex.Pattern;

public final class VaultIds {

    public static final String REGEX = "^[a-z0-9][a-z0-9-]{2,63}$";

    private static final Pattern PATTERN = Pattern.compile(REGEX);

    private VaultIds() {
    }

    public static void requireValid(String vaultId) {
        if (vaultId == null || !PATTERN.matcher(vaultId).matches()) {
            throw ApiException.badRequest(
                    "INVALID_VAULT_ID",
                    "vaultId must match " + REGEX);
        }
    }

    public static void requireMatch(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw ApiException.forbidden("VAULT_MISMATCH", "token is not valid for this vault");
        }
    }
}
