package com.worktrail.api.web;

import com.worktrail.api.security.DevicePrincipal;
import com.worktrail.api.storage.PresignService;
import com.worktrail.api.storage.dto.PresignRequest;
import com.worktrail.api.storage.dto.PresignResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PresignController {

    private final PresignService presignService;

    public PresignController(PresignService presignService) {
        this.presignService = presignService;
    }

    @PostMapping("/vaults/{vaultId}/presign")
    public PresignResponse presign(
            @PathVariable String vaultId,
            @AuthenticationPrincipal DevicePrincipal principal,
            @Valid @RequestBody PresignRequest request) {
        return presignService.presign(principal, vaultId, request);
    }
}
