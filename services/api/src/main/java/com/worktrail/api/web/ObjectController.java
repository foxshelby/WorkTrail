package com.worktrail.api.web;

import com.worktrail.api.security.DeviceAccess;
import com.worktrail.api.security.DevicePrincipal;
import com.worktrail.api.storage.ObjectUploadService;
import com.worktrail.api.storage.S3StorageService;
import com.worktrail.api.storage.dto.ObjectListResponse;
import com.worktrail.api.storage.dto.ObjectMetadata;
import com.worktrail.api.storage.dto.ObjectUploadResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Validated
@RestController
@RequestMapping("/api/v1")
public class ObjectController {

    private final S3StorageService storageService;
    private final ObjectUploadService uploadService;

    public ObjectController(S3StorageService storageService, ObjectUploadService uploadService) {
        this.storageService = storageService;
        this.uploadService = uploadService;
    }

    @GetMapping("/vaults/{vaultId}/objects")
    public ObjectListResponse list(
            @PathVariable String vaultId,
            @AuthenticationPrincipal DevicePrincipal principal,
            @RequestParam(defaultValue = "") String prefix,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "200") @Min(1) @Max(1000) int limit) {
        DeviceAccess.require(principal, vaultId);
        return storageService.list(vaultId, prefix, cursor, limit);
    }

    @GetMapping("/vaults/{vaultId}/objects/metadata")
    public ObjectMetadata head(
            @PathVariable String vaultId,
            @AuthenticationPrincipal DevicePrincipal principal,
            @RequestParam String key) {
        DeviceAccess.require(principal, vaultId);
        return storageService.head(vaultId, key);
    }

    @PostMapping(
            value = "/vaults/{vaultId}/objects/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ObjectUploadResponse upload(
            @PathVariable String vaultId,
            @AuthenticationPrincipal DevicePrincipal principal,
            @RequestParam("key") String key,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "contentType", required = false) String contentType) {
        DeviceAccess.require(principal, vaultId);
        return uploadService.upload(principal, vaultId, key, file, contentType);
    }
}
