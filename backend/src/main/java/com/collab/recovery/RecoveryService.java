package com.collab.recovery;

import com.collab.dto.operation.OperationCommand;
import com.collab.entity.Document;
import com.collab.entity.DocumentOperation;
import com.collab.entity.DocumentSnapshot;
import com.collab.exception.ConflictException;
import com.collab.exception.NotFoundException;
import com.collab.kafka.KafkaEventReplayService;
import com.collab.ot.Delta;
import com.collab.ot.DeltaDiff;
import com.collab.ot.RichTextDocument;
import com.collab.repository.DocumentOperationRepository;
import com.collab.repository.DocumentRepository;
import com.collab.repository.DocumentSnapshotRepository;
import com.collab.service.OperationService;
import com.collab.service.PermissionService;
import com.collab.service.SnapshotService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Snapshot + event replay recovery.
 *
 * <p>Recovery reads the latest snapshot, then replays every later event in
 * version order. Kafka is preferred because it is the durable event stream; if
 * Kafka is disabled, unreachable, or does not yet contain every version, the
 * PostgreSQL operation log is used instead. A repair is applied as a normal OT
 * operation so connected clients see it live and history is preserved.</p>
 */
@Service
public class RecoveryService {

    private static final Logger log = LoggerFactory.getLogger(RecoveryService.class);

    private final DocumentRepository documentRepository;
    private final DocumentSnapshotRepository snapshotRepository;
    private final DocumentOperationRepository operationRepository;
    private final PermissionService permissionService;
    private final OperationService operationService;
    private final SnapshotService snapshotService;
    private final KafkaEventReplayService kafkaReplayService;
    private final ObjectMapper objectMapper;

    public RecoveryService(DocumentRepository documentRepository,
                           DocumentSnapshotRepository snapshotRepository,
                           DocumentOperationRepository operationRepository,
                           PermissionService permissionService,
                           OperationService operationService,
                           SnapshotService snapshotService,
                           KafkaEventReplayService kafkaReplayService,
                           ObjectMapper objectMapper) {
        this.documentRepository = documentRepository;
        this.snapshotRepository = snapshotRepository;
        this.operationRepository = operationRepository;
        this.permissionService = permissionService;
        this.operationService = operationService;
        this.snapshotService = snapshotService;
        this.kafkaReplayService = kafkaReplayService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public RecoveryReport preview(UUID actorId, UUID documentId) {
        permissionService.requireView(actorId, documentId);
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));
        Recovered recovered = reconstruct(document);
        RichTextDocument current = RichTextDocument.fromDelta(parse(document.getContent()));
        return report(document, recovered, current.equals(recovered.content()), false);
    }

    @Transactional
    public RecoveryReport repair(UUID actorId, UUID documentId) {
        permissionService.requireEdit(actorId, documentId);
        Document document = documentRepository.findByIdForUpdate(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));

        Recovered recovered = reconstruct(document);
        RichTextDocument current = RichTextDocument.fromDelta(parse(document.getContent()));
        boolean matches = current.equals(recovered.content());
        boolean repaired = false;

        if (!matches) {
            Delta diff = DeltaDiff.between(current, recovered.content());
            if (!diff.isNoOp()) {
                operationService.apply(new OperationCommand(
                        documentId,
                        actorId,
                        UUID.randomUUID(),
                        "recovery-" + actorId,
                        document.getVersion(),
                        diff,
                        null,
                        null));
                repaired = true;
                document = documentRepository.findById(documentId)
                        .orElseThrow(() -> new NotFoundException("Document not found"));
                snapshotService.createSnapshotForCurrent(document);
            }
        }
        return report(document, recovered, matches, repaired);
    }

    private Recovered reconstruct(Document document) {
        UUID documentId = document.getId();
        long currentVersion = document.getVersion();
        RichTextDocument current = RichTextDocument.fromDelta(parse(document.getContent()));

        Optional<DocumentSnapshot> snapshot = snapshotRepository
                .findTopByDocumentIdAndVersionLessThanEqualOrderByVersionDesc(documentId, currentVersion);
        if (snapshot.isEmpty()) {
            return new Recovered(current, currentVersion, 0L, currentVersion, "DATABASE_CURRENT", 0);
        }
        DocumentSnapshot baseSnapshot = snapshot.get();
        RichTextDocument base = RichTextDocument.fromDelta(parse(baseSnapshot.getContent()));
        if (baseSnapshot.getVersion() == currentVersion) {
            // Validate the stored state against the independent snapshot even
            // when there are no newer events to replay.
            return new Recovered(base, currentVersion, baseSnapshot.getVersion(),
                    currentVersion, "SNAPSHOT", 0);
        }

        try {
            List<DocumentReplay.Event> kafkaEvents = kafkaReplayService
                    .replay(documentId, baseSnapshot.getVersion()).stream()
                    .map(event -> new DocumentReplay.Event(event.version(), event.delta()))
                    .toList();
            long kafkaLastVersion = kafkaEvents.isEmpty()
                    ? baseSnapshot.getVersion()
                    : kafkaEvents.getLast().version();
            if (kafkaLastVersion == currentVersion) {
                DocumentReplay.Result result = DocumentReplay.replay(
                        base, baseSnapshot.getVersion(), kafkaEvents, currentVersion);
                return new Recovered(result.content(), currentVersion, baseSnapshot.getVersion(),
                        result.version(), "KAFKA", result.applied());
            }
            log.info("Kafka replay for {} reached version {} of {}; using database log",
                    documentId, kafkaLastVersion, currentVersion);
        } catch (RuntimeException exception) {
            log.warn("Kafka replay unavailable for {} ({}); using database log",
                    documentId, exception.getMessage());
        }

        List<DocumentReplay.Event> databaseEvents = operationRepository
                .findByDocumentIdAndVersionGreaterThanOrderByVersionAsc(
                        documentId, baseSnapshot.getVersion())
                .stream()
                .map(operation -> new DocumentReplay.Event(
                        operation.getVersion(), parse(operation.getTransformedJson())))
                .toList();
        try {
            DocumentReplay.Result result = DocumentReplay.replay(
                    base, baseSnapshot.getVersion(), databaseEvents, currentVersion);
            return new Recovered(result.content(), currentVersion, baseSnapshot.getVersion(),
                    result.version(), "DATABASE", result.applied());
        } catch (IllegalStateException exception) {
            throw new ConflictException("Document history is incomplete: " + exception.getMessage());
        }
    }

    private RecoveryReport report(Document document, Recovered recovered,
                                  boolean matchesCurrent, boolean repaired) {
        String message;
        if (repaired) {
            message = "Document repaired from snapshot and replayed events";
        } else if (!matchesCurrent) {
            message = "Recovered state differs from the stored document; run repair";
        } else {
            message = "Document state matches the recovered state";
        }
        return new RecoveryReport(
                document.getId(),
                document.getTitle(),
                document.getVersion(),
                recovered.snapshotVersion(),
                recovered.recoveredVersion(),
                recovered.source(),
                recovered.eventsReplayed(),
                matchesCurrent,
                repaired,
                document.getVersion(),
                message);
    }

    private Delta parse(String json) {
        try {
            return objectMapper.readValue(json, Delta.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Corrupt delta JSON", exception);
        }
    }

    private record Recovered(
            RichTextDocument content,
            long currentVersion,
            long snapshotVersion,
            long recoveredVersion,
            String source,
            int eventsReplayed) {
    }
}
