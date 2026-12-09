package com.collab.repository;

import com.collab.entity.Document;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface DocumentRepository extends JpaRepository<Document, UUID> {

    /**
     * Serializes all edits for a document. PostgreSQL row locks work across
     * every backend instance, which makes the database the single source of
     * truth even when Redis routing is bypassed or a node is unavailable.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Document d where d.id = :id")
    Optional<Document> findByIdForUpdate(@Param("id") UUID id);

    @Query("select d from Document d where d.id = :id")
    Optional<Document> findByIdWithOwner(@Param("id") UUID id);

    @Query("""
            select count(d) from Document d
            where d.version - coalesce(
                (select max(s.version) from DocumentSnapshot s where s.document = d), 0) >= :threshold
            """)
    long countNeedingSnapshot(@Param("threshold") int threshold);
}
