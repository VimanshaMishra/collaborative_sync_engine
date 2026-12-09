package com.collab.dto.operation;

import com.collab.ot.Delta;

import java.time.Instant;
import java.util.UUID;

/** Application event fired after an operation commits successfully. */
public record OperationAcceptedEvent(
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
        Instant timestamp) {
}
