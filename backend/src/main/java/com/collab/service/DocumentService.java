package com.collab.service;

import com.collab.config.CollabProperties;
import com.collab.dto.operation.DocumentDeletedEvent;
import com.collab.dto.document.CollaboratorResponse;
import com.collab.dto.document.CreateDocumentRequest;
import com.collab.dto.document.DocumentResponse;
import com.collab.dto.document.DocumentSummary;
import com.collab.dto.document.UpdateDocumentRequest;
import com.collab.dto.auth.UserResponse;
import com.collab.dto.operation.OperationCommand;
import com.collab.entity.Document;
import com.collab.entity.DocumentPermission;
import com.collab.entity.PermissionRole;
import com.collab.entity.User;
import com.collab.exception.BadRequestException;
import com.collab.exception.NotFoundException;
import com.collab.ot.Delta;
import com.collab.ot.DeltaDiff;
import com.collab.ot.RichTextDocument;
import com.collab.repository.DocumentPermissionRepository;
import com.collab.repository.DocumentRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final DocumentPermissionRepository permissionRepository;
    private final PermissionService permissionService;
    private final UserService userService;
    private final OperationService operationService;
    private final CheckpointService checkpointService;
    private final SnapshotService snapshotService;
    private final ApplicationEventPublisher events;
    private final CollabProperties properties;
    private final ObjectMapper objectMapper;

    public DocumentService(DocumentRepository documentRepository,
                           DocumentPermissionRepository permissionRepository,
                           PermissionService permissionService,
                           UserService userService,
                           OperationService operationService,
                           CheckpointService checkpointService,
                           SnapshotService snapshotService,
                           ApplicationEventPublisher events,
                           CollabProperties properties,
                           ObjectMapper objectMapper) {
        this.events = events;
        this.properties = properties;
        this.documentRepository = documentRepository;
        this.permissionRepository = permissionRepository;
        this.permissionService = permissionService;
        this.userService = userService;
        this.operationService = operationService;
        this.checkpointService = checkpointService;
        this.snapshotService = snapshotService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public DocumentResponse create(UUID userId, CreateDocumentRequest request) {
        User user = userService.require(userId);
        String title = request.title() == null || request.title().isBlank()
                ? "Untitled document"
                : request.title().trim();
        Delta content = DocumentContent.normalize(request.content());

        Document document = new Document(UUID.randomUUID(), title, write(content), user);
        documentRepository.save(document);
        permissionRepository.save(new DocumentPermission(
                UUID.randomUUID(), document, user, PermissionRole.OWNER));
        checkpointService.createVersionCheckpoint(document, user, "Created");
        snapshotService.createInitialSnapshot(document);
        return get(userId, document.getId());
    }

    @Transactional(readOnly = true)
    public List<DocumentSummary> list(UUID userId, String query) {
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim();
        return permissionRepository.findForUser(userId, normalizedQuery).stream()
                .map(permission -> {
                    Document document = permission.getDocument();
                    return new DocumentSummary(
                            document.getId(),
                            document.getTitle(),
                            document.getVersion(),
                            permission.getRole(),
                            UserResponse.from(document.getOwner()),
                            document.getCreatedAt(),
                            document.getUpdatedAt(),
                            permission.getLastAccessedAt(),
                            permission.getRole() != PermissionRole.OWNER);
                })
                .toList();
    }

    @Transactional
    public DocumentResponse get(UUID userId, UUID documentId) {
        DocumentPermission permission = permissionService.requireView(userId, documentId);
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));
        permission.setLastAccessedAt(Instant.now());
        permissionRepository.save(permission);
        return toResponse(document, permission.getRole());
    }

    @Transactional
    public DocumentResponse update(UUID userId, UUID documentId, UpdateDocumentRequest request) {
        if (request.title() == null && request.content() == null) {
            throw new BadRequestException("Provide a title or content to update");
        }
        permissionService.requireEdit(userId, documentId);
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));

        if (request.title() != null) {
            String title = request.title().trim();
            if (title.isEmpty()) {
                throw new BadRequestException("Document title must not be empty");
            }
            document.setTitle(title);
        }

        if (request.content() != null) {
            Delta target = DocumentContent.normalize(request.content());
            RichTextDocument current = RichTextDocument.fromDelta(parse(document.getContent()));
            RichTextDocument targetDocument = RichTextDocument.fromDelta(target);
            Delta diff = DeltaDiff.between(current, targetDocument);
            if (!diff.isNoOp()) {
                operationService.apply(new OperationCommand(
                        documentId,
                        userId,
                        UUID.randomUUID(),
                        "rest-" + userId,
                        document.getVersion(),
                        diff,
                        null,
                        null));
            }
        }

        return get(userId, documentId);
    }

    @Transactional
    public void delete(UUID userId, UUID documentId) {
        permissionService.requireManage(userId, documentId);
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));
        documentRepository.delete(document);
        events.publishEvent(new DocumentDeletedEvent(documentId, properties.nodeId()));
        permissionService.evict(documentId);
    }

    @Transactional(readOnly = true)
    public DocumentResponse toResponse(Document document, PermissionRole role) {
        List<CollaboratorResponse> collaborators = permissionRepository.findCollaborators(document.getId()).stream()
                .map(permission -> {
                    User collaborator = permission.getUser();
                    return new CollaboratorResponse(
                            collaborator.getId(),
                            collaborator.getEmail(),
                            collaborator.getUsername(),
                            collaborator.getDisplayName(),
                            collaborator.getAvatarColor(),
                            permission.getRole(),
                            permission.getLastAccessedAt());
                })
                .toList();
        return new DocumentResponse(
                document.getId(),
                document.getTitle(),
                document.getVersion(),
                role,
                UserResponse.from(document.getOwner()),
                document.getLastEditedBy() == null ? null : UserResponse.from(document.getLastEditedBy()),
                parse(document.getContent()),
                document.getCreatedAt(),
                document.getUpdatedAt(),
                collaborators);
    }

    @Transactional(readOnly = true)
    public Delta readContent(UUID documentId) {
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));
        return parse(document.getContent());
    }

    private Delta parse(String json) {
        try {
            return objectMapper.readValue(json, Delta.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Corrupt document content JSON", exception);
        }
    }

    private String write(Delta delta) {
        try {
            return objectMapper.writeValueAsString(delta);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize document content", exception);
        }
    }
}
