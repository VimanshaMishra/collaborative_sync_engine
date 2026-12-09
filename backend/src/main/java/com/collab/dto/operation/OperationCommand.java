package com.collab.dto.operation;

import com.collab.ot.Delta;

import java.util.UUID;

public record OperationCommand(
        UUID documentId,
        UUID userId,
        UUID operationId,
        String clientId,
        long baseVersion,
        Delta delta,
        String originNode,
        String originSessionId) {
}
