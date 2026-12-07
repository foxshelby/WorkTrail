package com.worktrail.api.security;

import com.worktrail.api.domain.VaultIds;
import com.worktrail.api.error.ApiException;

public final class DeviceAccess {

    private DeviceAccess() {
    }

    public static void require(DevicePrincipal principal, String vaultId) {
        if (principal == null) {
            throw ApiException.unauthorized("UNAUTHORIZED", "a paired device token is required");
        }
        VaultIds.requireValid(vaultId);
        VaultIds.requireMatch(principal.vaultId(), vaultId);
    }
}
