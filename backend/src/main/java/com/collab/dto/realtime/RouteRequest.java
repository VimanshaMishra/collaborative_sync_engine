package com.collab.dto.realtime;

import com.collab.ot.Delta;

import java.util.UUID;

public record RouteRequest(
        UUID documentId,
        UUID userId,
        UUID operationId,
        String clientId,
        long baseVersion,
        Delta delta,
        String originNode,
        String originSessionId) {
}
