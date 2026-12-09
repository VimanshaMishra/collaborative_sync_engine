package com.collab.service;

import com.collab.config.CollabProperties;
import com.collab.entity.Document;
import com.collab.entity.DocumentOperation;
import com.collab.entity.DocumentSnapshot;
import com.collab.ot.Delta;
import com.collab.ot.RichTextDocument;
import com.collab.repository.DocumentOperationRepository;
import com.collab.repository.DocumentRepository;
import com.collab.repository.DocumentSnapshotRepository;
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
 * Snapshot generation. A snapshot is a materialized document state at a
 * version. Recovery loads the latest snapshot and replays later events, so the
 * number of replayed operations is bounded by the snapshot interval.
 */
@Service
public class SnapshotService {

    private static final Logger log = LoggerFactory.getLogger(SnapshotService.class);

    private final DocumentRepository documentRepository;
    private final DocumentSnapshotRepository snapshotRepository;
    private final DocumentOperationRepository operationRepository;
    private final ObjectMapper objectMapper;
    private final CollabProperties properties;

    public SnapshotService(DocumentRepository documentRepository,
                           DocumentSnapshotRepository snapshotRepository,
                           DocumentOperationRepository operationRepository,
                           ObjectMapper objectMapper,
                           CollabProperties properties) {
        this.documentRepository = documentRepository;
        this.snapshotRepository = snapshotRepository;
        this.operationRepository = operationRepository;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Transactional
    public void createInitialSnapshot(Document document) {
        createSnapshotAt(document, document.getVersion(), document.getContent());
    }

    @Transactional
    public Optional<DocumentSnapshot> createSnapshot(UUID documentId, long targetVersion) {
        Document document = documentRepository.findById(documentId).orElse(null);
        if (document == null) {
            return Optional.empty();
        }
        if (snapshotRepository.existsByDocumentIdAndVersion(documentId, targetVersion)) {
            return snapshotRepository.findByDocumentIdAndVersion(documentId, targetVersion);
        }
        if (targetVersion < 1 || targetVersion > document.getVersion()) {
            log.warn("Refusing snapshot for {} at invalid version {} (current {})",
                    documentId, targetVersion, document.getVersion());
            return Optional.empty();
        }
        String content;
        if (targetVersion == document.getVersion()) {
            content = document.getContent();
        } else {
            content = reconstructContent(documentId, targetVersion);
        }
        DocumentSnapshot snapshot = createSnapshotAt(document, targetVersion, content);
        prune(documentId);
        return Optional.of(snapshot);
    }

    @Transactional
    public void createSnapshotForCurrent(Document document) {
        createSnapshotAt(document, document.getVersion(), document.getContent());
        prune(document.getId());
    }

    @Transactional(readOnly = true)
    public Optional<DocumentSnapshot> latestSnapshot(UUID documentId) {
        return snapshotRepository.findTopByDocumentIdOrderByVersionDesc(documentId);
    }

    private DocumentSnapshot createSnapshotAt(Document document, long version, String content) {
        return snapshotRepository.findByDocumentIdAndVersion(document.getId(), version)
                .orElseGet(() -> snapshotRepository.save(
                        new DocumentSnapshot(UUID.randomUUID(), document, version, content)));
    }

    private String reconstructContent(UUID documentId, long targetVersion) {
        // A newer snapshot may already exist when Kafka redelivers an older
        // event; use the newest snapshot that does not overshoot the target.
        Optional<DocumentSnapshot> latest = snapshotRepository
                .findTopByDocumentIdAndVersionLessThanEqualOrderByVersionDesc(documentId, targetVersion);
        long fromVersion = latest.map(DocumentSnapshot::getVersion).orElse(0L);
        RichTextDocument document = latest
                .map(snapshot -> RichTextDocument.fromDelta(parse(snapshot.getContent())))
                .orElseGet(RichTextDocument::empty);
        List<DocumentOperation> operations = operationRepository
                .findByDocumentIdAndVersionGreaterThanAndVersionLessThanEqualOrderByVersionAsc(
                        documentId, fromVersion, targetVersion);
        long expectedVersion = fromVersion + 1;
        for (DocumentOperation operation : operations) {
            if (operation.getVersion() != expectedVersion) {
                throw new IllegalStateException("Missing operation version " + expectedVersion
                        + " while building snapshot for " + documentId);
            }
            document = parse(operation.getTransformedJson()).apply(document);
            expectedVersion++;
        }
        if (expectedVersion != targetVersion + 1) {
            throw new IllegalStateException("Could not reconstruct document " + documentId
                    + " at version " + targetVersion + " (reached " + (expectedVersion - 1) + ")");
        }
        return write(document.toDelta());
    }

    private void prune(UUID documentId) {
        List<DocumentSnapshot> snapshots = snapshotRepository.findAllByDocumentIdOrderByVersionDesc(documentId);
        int keep = Math.max(1, properties.snapshot().keep());
        if (snapshots.size() > keep) {
            snapshotRepository.deleteAll(snapshots.subList(keep, snapshots.size()));
        }
    }

    private Delta parse(String json) {
        try {
            return objectMapper.readValue(json, Delta.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Corrupt delta JSON", exception);
        }
    }

    private String write(Delta delta) {
        try {
            return objectMapper.writeValueAsString(delta);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize delta", exception);
        }
    }
}
