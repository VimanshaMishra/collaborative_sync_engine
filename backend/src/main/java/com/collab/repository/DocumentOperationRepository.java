package com.collab.repository;

import com.collab.entity.DocumentOperation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentOperationRepository extends JpaRepository<DocumentOperation, UUID> {

    Optional<DocumentOperation> findByOperationId(UUID operationId);

    List<DocumentOperation> findByDocumentIdAndVersionGreaterThanOrderByVersionAsc(UUID documentId, long version);

    List<DocumentOperation> findByDocumentIdAndVersionGreaterThanAndVersionLessThanEqualOrderByVersionAsc(
            UUID documentId, long afterVersion, long upToVersion);

    List<DocumentOperation> findByDocumentIdAndVersionLessThanEqualOrderByVersionAsc(UUID documentId, long version);

    Optional<DocumentOperation> findByDocumentIdAndVersion(UUID documentId, long version);

    boolean existsByDocumentIdAndVersion(UUID documentId, long version);

    long countByDocumentId(UUID documentId);

    void deleteByDocumentId(UUID documentId);
}
