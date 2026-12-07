package com.worktrail.api.web;

import com.worktrail.api.error.ApiException;
import com.worktrail.api.security.DevicePrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class MeController {

    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal DevicePrincipal principal) {
        if (principal == null) {
            throw ApiException.unauthorized("UNAUTHORIZED", "a paired device token is required");
        }
        return new MeResponse(principal.vaultId(), principal.deviceId(), principal.deviceName());
    }

    public record MeResponse(String vaultId, String deviceId, String deviceName) {
    }
}
