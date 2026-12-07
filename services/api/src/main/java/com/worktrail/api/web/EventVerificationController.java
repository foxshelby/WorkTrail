package com.worktrail.api.web;

import com.worktrail.api.events.EventChainVerifier;
import com.worktrail.api.events.EventVerificationRequest;
import com.worktrail.api.events.VerificationResult;
import com.worktrail.api.security.DeviceAccess;
import com.worktrail.api.security.DevicePrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class EventVerificationController {

    private final EventChainVerifier verifier;

    public EventVerificationController(EventChainVerifier verifier) {
        this.verifier = verifier;
    }

    @PostMapping("/vaults/{vaultId}/events/verify")
    public VerificationResult verify(
            @PathVariable String vaultId,
            @AuthenticationPrincipal DevicePrincipal principal,
            @Valid @RequestBody EventVerificationRequest request) {
        DeviceAccess.require(principal, vaultId);
        return verifier.verify(vaultId, request.events());
    }
}
