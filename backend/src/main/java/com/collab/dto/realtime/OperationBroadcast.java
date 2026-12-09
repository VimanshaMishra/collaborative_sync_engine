package com.collab.dto.realtime;

import com.collab.ot.Delta;

import java.time.Instant;
import java.util.UUID;

public record OperationBroadcast(
        String type,
        UUID documentId,
        long version,
        UUID operationId,
        String clientId,
        UUID userId,
        long baseVersion,
        Delta delta,
        Instant timestamp) {

    public static OperationBroadcast from(com.collab.dto.operation.DocumentOperationEvent event) {
        return new OperationBroadcast(
                "operation",
                event.documentId(),
                event.version(),
                event.operationId(),
                event.clientId(),
                event.userId(),
                event.baseVersion(),
                event.delta(),
                event.timestamp());
    }
}
