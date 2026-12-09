package com.collab.repository;

import com.collab.entity.DocumentPermission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentPermissionRepository extends JpaRepository<DocumentPermission, UUID> {

    Optional<DocumentPermission> findByDocumentIdAndUserId(UUID documentId, UUID userId);

    @Query("""
            select p from DocumentPermission p
            join fetch p.document d
            join fetch d.owner
            left join fetch p.user
            where p.document.id = :documentId
            order by p.role asc, p.createdAt asc
            """)
    List<DocumentPermission> findCollaborators(@Param("documentId") UUID documentId);

    @Query("""
            select p from DocumentPermission p
            join fetch p.document d
            join fetch d.owner
            where p.user.id = :userId
              and (:q is null or lower(d.title) like lower(concat('%', cast(:q as string), '%')))
            order by coalesce(p.lastAccessedAt, p.createdAt) desc
            """)
    List<DocumentPermission> findForUser(@Param("userId") UUID userId, @Param("q") String query);

    long countByDocumentId(UUID documentId);

    @Modifying
    @Query("update DocumentPermission p set p.lastAccessedAt = :accessedAt where p.id = :id")
    void touch(@Param("id") UUID id, @Param("accessedAt") Instant accessedAt);

    @Modifying
    @Query("delete from DocumentPermission p where p.document.id = :documentId and p.user.id = :userId")
    int deleteCollaborator(@Param("documentId") UUID documentId, @Param("userId") UUID userId);

    void deleteByDocumentId(UUID documentId);
}
