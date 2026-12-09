package com.collab.repository;

import com.collab.entity.DocumentVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentVersionRepository extends JpaRepository<DocumentVersion, UUID> {

    List<DocumentVersion> findAllByDocumentIdOrderByVersionDesc(UUID documentId);

    Optional<DocumentVersion> findByIdAndDocumentId(UUID id, UUID documentId);

    Optional<DocumentVersion> findTopByDocumentIdAndVersionOrderByCreatedAtDesc(UUID documentId, long version);

    boolean existsByDocumentIdAndVersion(UUID documentId, long version);

    void deleteByDocumentId(UUID documentId);
}
