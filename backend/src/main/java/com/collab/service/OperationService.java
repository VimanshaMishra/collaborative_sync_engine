package com.collab.service;

import com.collab.config.CollabProperties;
import com.collab.dto.operation.DocumentOperationEvent;
import com.collab.dto.operation.OperationAcceptedEvent;
import com.collab.dto.operation.OperationCommand;
import com.collab.dto.operation.OperationResult;
import com.collab.entity.Document;
import com.collab.entity.DocumentOperation;
import com.collab.entity.OutboxEvent;
import com.collab.entity.User;
import com.collab.exception.BadRequestException;
import com.collab.exception.ConflictException;
import com.collab.exception.NotFoundException;
import com.collab.exception.ResyncRequiredException;
import com.collab.ot.Delta;
import com.collab.ot.OperationalTransformation;
import com.collab.ot.RichTextDocument;
import com.collab.repository.DocumentOperationRepository;
import com.collab.repository.DocumentRepository;
import com.collab.repository.OutboxRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Authoritative write path for document edits.
 *
 * <p>The PostgreSQL row lock serializes operations per document across all
 * backend instances. Stale operations are transformed against every accepted
 * operation since their base version, then applied to the current state. The
 * operation, new document state, outbox event, and periodic checkpoint commit
 * atomically. Redis/Kafka delivery happens only after commit.</p>
 */
@Service
public class OperationService {

    private static final Logger log = LoggerFactory.getLogger(OperationService.class);

    private final DocumentRepository documentRepository;
    private final DocumentOperationRepository operationRepository;
    private final OutboxRepository outboxRepository;
    private final PermissionService permissionService;
    private final CheckpointService checkpointService;
    private final OperationalTransformation transformation;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final CollabProperties properties;

    public OperationService(DocumentRepository documentRepository,
                            DocumentOperationRepository operationRepository,
                            OutboxRepository outboxRepository,
                            PermissionService permissionService,
                            CheckpointService checkpointService,
                            OperationalTransformation transformation,
                            ObjectMapper objectMapper,
                            ApplicationEventPublisher eventPublisher,
                            CollabProperties properties) {
        this.documentRepository = documentRepository;
        this.operationRepository = operationRepository;
        this.outboxRepository = outboxRepository;
        this.permissionService = permissionService;
        this.checkpointService = checkpointService;
        this.transformation = transformation;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
        this.properties = properties;
    }

    @Transactional
    public OperationResult apply(OperationCommand command) {
        Objects.requireNonNull(command.documentId(), "documentId");
        Objects.requireNonNull(command.userId(), "userId");
        Objects.requireNonNull(command.operationId(), "operationId");
        Objects.requireNonNull(command.delta(), "delta");
        if (command.clientId() == null || command.clientId().isBlank()) {
            throw new BadRequestException("clientId is required for deterministic conflict resolution");
        }
        if (command.delta().isNoOp()) {
            throw new BadRequestException("Operation does not change the document");
        }

        var permission = permissionService.requireEdit(command.userId(), command.documentId());
        User user = permission.getUser();

        Document document = documentRepository.findByIdForUpdate(command.documentId())
                .orElseThrow(() -> new NotFoundException("Document not found"));

        Optional<DocumentOperation> existing = operationRepository.findByOperationId(command.operationId());
        if (existing.isPresent()) {
            DocumentOperation operation = existing.get();
            if (!operation.getDocument().getId().equals(command.documentId())) {
                throw new ConflictException("operationId has already been used for another document");
            }
            return new OperationResult(
                    command.documentId(),
                    command.operationId(),
                    operation.getVersion(),
                    operation.getBaseVersion(),
                    parse(operation.getTransformedJson()),
                    true);
        }

        if (command.baseVersion() < 1 || command.baseVersion() > document.getVersion()) {
            throw new ResyncRequiredException(document.getVersion(),
                    "Client version " + command.baseVersion() + " is not valid for document version "
                            + document.getVersion());
        }
        long staleVersionCount = document.getVersion() - command.baseVersion();
        if (staleVersionCount > properties.maxStaleVersions()) {
            throw new ResyncRequiredException(document.getVersion(),
                    "Client is too far behind; reload the document state");
        }

        List<DocumentOperation> staleOperations = operationRepository
                .findByDocumentIdAndVersionGreaterThanOrderByVersionAsc(command.documentId(), command.baseVersion());
        if (staleOperations.size() != staleVersionCount) {
            throw new ResyncRequiredException(document.getVersion(),
                    "Operation history is incomplete; reload the document state");
        }

        RichTextDocument current = RichTextDocument.fromDelta(parse(document.getContent()));
        int baseDocumentLength = staleOperations.isEmpty()
                ? current.length()
                : staleOperations.getFirst().getBaseLength();
        if (command.delta().baseLength() > baseDocumentLength) {
            throw new BadRequestException("Operation is based on a document length that does not match version "
                    + command.baseVersion());
        }

        Delta transformed = command.delta();
        for (DocumentOperation accepted : staleOperations) {
            Delta acceptedDelta = parse(accepted.getTransformedJson());
            transformed = transformation.transform(
                    transformed,
                    acceptedDelta,
                    command.clientId(),
                    accepted.getClientId(),
                    accepted.getBaseLength()).aPrime();
        }

        if (transformed.baseLength() > current.length()) {
            throw new ResyncRequiredException(document.getVersion(),
                    "Transformed operation does not match the current document length");
        }

        RichTextDocument updated = transformed.apply(current);
        long newVersion = document.getVersion() + 1;

        document.setContent(write(updated.toDelta()));
        document.setVersion(newVersion);
        document.setLastEditedBy(user);
        documentRepository.save(document);

        DocumentOperation operation = new DocumentOperation(
                UUID.randomUUID(),
                document,
                newVersion,
                command.baseVersion(),
                command.operationId(),
                command.clientId(),
                user,
                write(command.delta()),
                write(transformed),
                current.length(),
                updated.length());
        operationRepository.save(operation);

        Instant timestamp = Instant.now();
        DocumentOperationEvent durableEvent = new DocumentOperationEvent(
                command.operationId(),
                command.documentId(),
                newVersion,
                command.operationId(),
                command.clientId(),
                command.userId(),
                command.baseVersion(),
                transformed,
                current.length(),
                updated.length(),
                null,
                null,
                null,
                timestamp);
        outboxRepository.save(new OutboxEvent(
                UUID.randomUUID(),
                command.documentId(),
                "document.operation",
                command.documentId().toString(),
                writeJson(durableEvent)));

        int versionInterval = Math.max(1, properties.version().interval());
        if (newVersion % versionInterval == 0) {
            checkpointService.createVersionCheckpoint(document, user, "Autosave v" + newVersion);
        }

        eventPublisher.publishEvent(new OperationAcceptedEvent(
                command.documentId(),
                newVersion,
                command.operationId(),
                command.clientId(),
                command.userId(),
                command.baseVersion(),
                transformed,
                current.length(),
                updated.length(),
                command.originNode(),
                command.originSessionId(),
                timestamp));

        log.debug("Applied operation {} to document {}: v{} -> v{} ({} chars)",
                command.operationId(), command.documentId(), command.baseVersion(), newVersion, updated.length());
        return new OperationResult(
                command.documentId(), command.operationId(), newVersion, command.baseVersion(), transformed, false);
    }

    private Delta parse(String json) {
        try {
            return objectMapper.readValue(json, Delta.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Corrupt operation delta JSON", exception);
        }
    }

    private String write(Delta delta) {
        return writeJson(delta);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize operation payload", exception);
        }
    }
}
