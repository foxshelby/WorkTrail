package com.worktrail.api.web.dto;

import com.worktrail.api.domain.VaultIds;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PairingRequest(
        @NotBlank
        @Pattern(regexp = VaultIds.REGEX)
        String vaultId,

        @NotBlank
        @Size(max = 80)
        String deviceName,

        @NotBlank
        @Size(max = 128)
        String pairingCode
) {
}
