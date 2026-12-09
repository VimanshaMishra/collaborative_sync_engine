package com.collab.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "document_snapshots",
        uniqueConstraints = @UniqueConstraint(name = "uk_snapshot_document_version", columnNames = "document_id,version"),
        indexes = @Index(name = "idx_snapshots_document_version", columnList = "document_id,version"))
public class DocumentSnapshot {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private Document document;

    @Column(nullable = false)
    private long version;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DocumentSnapshot() {
    }

    public DocumentSnapshot(UUID id, Document document, long version, String content) {
        this.id = id;
        this.document = document;
        this.version = version;
        this.content = content;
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

    public Instant getCreatedAt() {
        return createdAt;
    }
}
