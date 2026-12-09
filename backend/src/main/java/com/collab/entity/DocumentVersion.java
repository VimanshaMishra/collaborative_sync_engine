package com.collab.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * A named/history checkpoint. Unlike a snapshot (an internal recovery
 * optimization), a version is user-facing and stores the full rich-text
 * content at that version so it can be previewed and restored directly.
 */
@Entity
@Table(name = "document_versions", indexes = {
        @Index(name = "idx_versions_document_version", columnList = "document_id,version"),
        @Index(name = "idx_versions_document_created", columnList = "document_id,created_at")
})
public class DocumentVersion {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private Document document;

    @Column(nullable = false)
    private long version;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Column(length = 255)
    private String label;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DocumentVersion() {
    }

    public DocumentVersion(UUID id, Document document, long version, String content, String label, User createdBy) {
        this.id = id;
        this.document = document;
        this.version = version;
        this.content = content;
        this.label = label;
        this.createdBy = createdBy;
    }

    public UUID getId() {
        return id;
    }

    public Document getDocument() {
        return document;
    }

    public long getVersion() {
        return version;
    }

    public String getContent() {
        return content;
    }

    public String getLabel() {
        return label;
    }

    public User getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
