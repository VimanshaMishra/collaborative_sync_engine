package com.collab.service;

import com.collab.dto.auth.UserResponse;
import com.collab.dto.document.DocumentResponse;
import com.collab.dto.operation.OperationCommand;
import com.collab.dto.version.VersionDetail;
import com.collab.dto.version.VersionSummary;
import com.collab.entity.Document;
import com.collab.entity.DocumentVersion;
import com.collab.entity.User;
import com.collab.exception.NotFoundException;
import com.collab.ot.Delta;
import com.collab.ot.DeltaDiff;
import com.collab.ot.RichTextDocument;
import com.collab.repository.DocumentRepository;
import com.collab.repository.DocumentVersionRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class VersionService {

    private final DocumentVersionRepository versionRepository;
    private final DocumentRepository documentRepository;
    private final PermissionService permissionService;
    private final OperationService operationService;
    private final CheckpointService checkpointService;
    private final DocumentService documentService;
    private final UserService userService;
    private final ObjectMapper objectMapper;

    public VersionService(DocumentVersionRepository versionRepository,
                          DocumentRepository documentRepository,
                          PermissionService permissionService,
                          OperationService operationService,
                          CheckpointService checkpointService,
                          DocumentService documentService,
                          UserService userService,
                          ObjectMapper objectMapper) {
        this.versionRepository = versionRepository;
        this.documentRepository = documentRepository;
        this.permissionService = permissionService;
        this.operationService = operationService;
        this.checkpointService = checkpointService;
        this.documentService = documentService;
        this.userService = userService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<VersionSummary> list(UUID userId, UUID documentId) {
        permissionService.requireView(userId, documentId);
        return versionRepository.findAllByDocumentIdOrderByVersionDesc(documentId).stream()
                .map(version -> new VersionSummary(
                        version.getId(),
                        version.getVersion(),
                        version.getLabel(),
                        version.getCreatedBy() == null ? null : UserResponse.from(version.getCreatedBy()),
                        version.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public VersionDetail get(UUID userId, UUID documentId, UUID versionId) {
        permissionService.requireView(userId, documentId);
        DocumentVersion version = versionRepository.findByIdAndDocumentId(versionId, documentId)
                .orElseThrow(() -> new NotFoundException("Version not found"));
        return new VersionDetail(
                version.getId(),
                version.getVersion(),
                version.getLabel(),
                parse(version.getContent()),
                version.getCreatedAt());
    }

    @Transactional
    public VersionDetail createManualCheckpoint(UUID userId, UUID documentId, String label) {
        permissionService.requireEdit(userId, documentId);
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));
        User user = userService.require(userId);
        String checkpointLabel = label == null || label.isBlank()
                ? "Manual checkpoint v" + document.getVersion()
                : label.trim();
        DocumentVersion version = checkpointService.createVersionCheckpoint(document, user, checkpointLabel);
        return new VersionDetail(
                version.getId(),
                version.getVersion(),
                version.getLabel(),
                parse(version.getContent()),
                version.getCreatedAt());
    }

    /**
     * Restoring a version is expressed as a normal OT operation (a diff from
     * current content to target content), so every connected client receives
     * the change live and a new version is appended instead of rewriting
     * history.
     */
    @Transactional
    public DocumentResponse restore(UUID userId, UUID documentId, UUID versionId) {
        permissionService.requireEdit(userId, documentId);
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));
        DocumentVersion target = versionRepository.findByIdAndDocumentId(versionId, documentId)
                .orElseThrow(() -> new NotFoundException("Version not found"));

        RichTextDocument current = RichTextDocument.fromDelta(parse(document.getContent()));
        RichTextDocument targetContent = RichTextDocument.fromDelta(parse(target.getContent()));
        Delta diff = DeltaDiff.between(current, targetContent);
        if (!diff.isNoOp()) {
            operationService.apply(new OperationCommand(
                    documentId,
                    userId,
                    UUID.randomUUID(),
                    "restore-" + userId,
                    document.getVersion(),
                    diff,
                    null,
                    null));
            Document refreshed = documentRepository.findById(documentId)
                    .orElseThrow(() -> new NotFoundException("Document not found"));
            User user = userService.require(userId);
            checkpointService.createVersionCheckpoint(
                    refreshed, user, "Restored v" + target.getVersion());
        }
        return documentService.get(userId, documentId);
    }

    private Delta parse(String json) {
        try {
            return objectMapper.readValue(json, Delta.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Corrupt version content JSON", exception);
        }
    }
}
