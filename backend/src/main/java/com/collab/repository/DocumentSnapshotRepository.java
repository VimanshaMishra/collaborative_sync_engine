package com.collab.repository;

import com.collab.entity.DocumentSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentSnapshotRepository extends JpaRepository<DocumentSnapshot, UUID> {

    Optional<DocumentSnapshot> findTopByDocumentIdOrderByVersionDesc(UUID documentId);

    Optional<DocumentSnapshot> findTopByDocumentIdAndVersionLessThanEqualOrderByVersionDesc(
            UUID documentId, long version);

    Optional<DocumentSnapshot> findByDocumentIdAndVersion(UUID documentId, long version);

    boolean existsByDocumentIdAndVersion(UUID documentId, long version);

    List<DocumentSnapshot> findAllByDocumentIdOrderByVersionDesc(UUID documentId);

    void deleteByDocumentIdAndVersionLessThan(UUID documentId, long version);

    void deleteByDocumentId(UUID documentId);
}
