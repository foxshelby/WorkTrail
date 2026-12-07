package com.worktrail.api.web;

import com.worktrail.api.project.ProjectSnapshot;
import com.worktrail.api.project.ProjectSnapshotService;
import com.worktrail.api.project.dto.ProjectSaveRequest;
import com.worktrail.api.project.dto.ProjectSaveResponse;
import com.worktrail.api.project.dto.ProjectSnapshotResponse;
import com.worktrail.api.security.DeviceAccess;
import com.worktrail.api.security.DevicePrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/vaults/{vaultId}/projects")
public class ProjectController {

    private final ProjectSnapshotService snapshots;

    public ProjectController(ProjectSnapshotService snapshots) {
        this.snapshots = snapshots;
    }

    @GetMapping("/{projectId}")
    public ProjectSnapshotResponse get(
            @PathVariable String vaultId,
            @PathVariable String projectId,
            @AuthenticationPrincipal DevicePrincipal principal) {
        DeviceAccess.require(principal, vaultId);
        ProjectSnapshot snapshot = snapshots.latest(vaultId, projectId)
                .orElseThrow(() -> com.worktrail.api.error.ApiException.notFound(
                        "PROJECT_NOT_FOUND", "project does not exist"));
        return new ProjectSnapshotResponse(snapshot.projectId(), snapshot.version(), snapshot.savedAt(), snapshot.project());
    }

    @PutMapping("/{projectId}")
    public ProjectSaveResponse put(
            @PathVariable String vaultId,
            @PathVariable String projectId,
            @AuthenticationPrincipal DevicePrincipal principal,
            @Valid @RequestBody ProjectSaveRequest request) {
        DeviceAccess.require(principal, vaultId);
        ProjectSnapshot saved = snapshots.save(vaultId, projectId, request.baseVersion(), request.project());
        return new ProjectSaveResponse(saved.projectId(), saved.version(), saved.savedAt());
    }
}
