package com.collab.dto.operation;

import com.collab.ot.Delta;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable event published to Kafka and used as the Redis cross-instance
 * broadcast payload. Origin fields are only populated for live broadcasts and
 * are intentionally not part of the durable Kafka record.
 */
public record DocumentOperationEvent(
        UUID eventId,
        UUID documentId,
        long version,
        UUID operationId,
        String clientId,
        UUID userId,
        long baseVersion,
        Delta delta,
        int baseLength,
        int resultLength,
        String originNode,
        String originSessionId,
        String processedByNode,
        Instant timestamp) {
}
