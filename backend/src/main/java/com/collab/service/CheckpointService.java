package com.collab.service;

import com.collab.entity.Document;
import com.collab.entity.DocumentVersion;
import com.collab.entity.User;
import com.collab.repository.DocumentVersionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Writes user-facing history checkpoints without depending on read services. */
@Service
public class CheckpointService {

    private final DocumentVersionRepository versionRepository;

    public CheckpointService(DocumentVersionRepository versionRepository) {
        this.versionRepository = versionRepository;
    }

    @Transactional
    public DocumentVersion createVersionCheckpoint(Document document, User createdBy, String label) {
        if (versionRepository.existsByDocumentIdAndVersion(document.getId(), document.getVersion())) {
            return versionRepository
                    .findTopByDocumentIdAndVersionOrderByCreatedAtDesc(document.getId(), document.getVersion())
                    .orElseThrow();
        }
        DocumentVersion version = new DocumentVersion(
                UUID.randomUUID(), document, document.getVersion(), document.getContent(), label, createdBy);
        return versionRepository.save(version);
    }
}
