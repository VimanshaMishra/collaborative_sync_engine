package com.collab.repository;

import com.collab.entity.DocumentInvite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface DocumentInviteRepository extends JpaRepository<DocumentInvite, UUID> {

    Optional<DocumentInvite> findByToken(String token);

    void deleteByDocumentId(UUID documentId);

    void deleteByExpiresAtBefore(Instant cutoff);
}
