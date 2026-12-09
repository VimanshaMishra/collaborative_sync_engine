package com.collab.controller;

import com.collab.dto.document.DocumentResponse;
import com.collab.dto.version.CreateVersionRequest;
import com.collab.dto.version.VersionDetail;
import com.collab.dto.version.VersionSummary;
import com.collab.security.UserPrincipal;
import com.collab.service.VersionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/documents/{documentId}/versions")
public class VersionController {

    private final VersionService versionService;

    public VersionController(VersionService versionService) {
        this.versionService = versionService;
    }

    @GetMapping
    public List<VersionSummary> list(@AuthenticationPrincipal UserPrincipal principal,
                                     @PathVariable UUID documentId) {
        return versionService.list(principal.id(), documentId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VersionDetail createCheckpoint(@AuthenticationPrincipal UserPrincipal principal,
                                          @PathVariable UUID documentId,
                                          @Valid @RequestBody(required = false) CreateVersionRequest request) {
        String label = request == null ? null : request.label();
        return versionService.createManualCheckpoint(principal.id(), documentId, label);
    }

    @GetMapping("/{versionId}")
    public VersionDetail get(@AuthenticationPrincipal UserPrincipal principal,
                             @PathVariable UUID documentId,
                             @PathVariable UUID versionId) {
        return versionService.get(principal.id(), documentId, versionId);
    }

    @PostMapping("/{versionId}/restore")
    public DocumentResponse restore(@AuthenticationPrincipal UserPrincipal principal,
                                    @PathVariable UUID documentId,
                                    @PathVariable UUID versionId) {
        return versionService.restore(principal.id(), documentId, versionId);
    }
}
