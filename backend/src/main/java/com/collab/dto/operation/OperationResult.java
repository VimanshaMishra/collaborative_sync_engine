package com.collab.dto.operation;

import com.collab.ot.Delta;

import java.util.UUID;

public record OperationResult(
        UUID documentId,
        UUID operationId,
        long version,
        long baseVersion,
        Delta delta,
        boolean duplicate) {
}
