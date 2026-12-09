package com.collab.dto.realtime;

import java.util.UUID;

public record RouteError(
        String originNode,
        String originSessionId,
        UUID userId,
        UUID operationId,
        UUID documentId,
        String code,
        String message,
        Long currentVersion) {
}
