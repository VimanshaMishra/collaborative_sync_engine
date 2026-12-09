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
@Table(name = "document_operations",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_operation_id", columnNames = "operation_id"),
                @UniqueConstraint(name = "uk_document_version", columnNames = "document_id,version")
        },
        indexes = @Index(name = "idx_operations_document_version", columnList = "document_id,version"))
public class DocumentOperation {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private Document document;

    @Column(nullable = false)
    private long version;

    @Column(name = "base_version", nullable = false)
    private long baseVersion;

    @Column(name = "operation_id", nullable = false)
    private UUID operationId;

    @Column(name = "client_id", nullable = false, length = 100)
    private String clientId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "operation_json", nullable = false, columnDefinition = "text")
    private String operationJson;

    @Column(name = "transformed_json", nullable = false, columnDefinition = "text")
    private String transformedJson;

    @Column(name = "base_length", nullable = false)
    private int baseLength;

    @Column(name = "result_length", nullable = false)
    private int resultLength;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DocumentOperation() {
    }

    public DocumentOperation(
            UUID id,
            Document document,
            long version,
            long baseVersion,
            UUID operationId,
            String clientId,
            User user,
            String operationJson,
            String transformedJson,
            int baseLength,
            int resultLength) {
        this.id = id;
        this.document = document;
        this.version = version;
        this.baseVersion = baseVersion;
        this.operationId = operationId;
        this.clientId = clientId;
        this.user = user;
        this.operationJson = operationJson;
        this.transformedJson = transformedJson;
        this.baseLength = baseLength;
        this.resultLength = resultLength;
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

    public long getBaseVersion() {
        return baseVersion;
    }

    public UUID getOperationId() {
        return operationId;
    }

    public String getClientId() {
        return clientId;
    }

    public User getUser() {
        return user;
    }

    public String getOperationJson() {
        return operationJson;
    }

    public String getTransformedJson() {
        return transformedJson;
    }

    public int getBaseLength() {
        return baseLength;
    }

    public int getResultLength() {
        return resultLength;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
