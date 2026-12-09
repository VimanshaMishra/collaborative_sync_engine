package com.collab.dto.realtime;

import com.collab.ot.Delta;

import java.util.UUID;

/** Delivered to the originating node when a forwarded operation is a duplicate. */
public record DistributedAck(
        String originNode,
        String originSessionId,
        UUID userId,
        UUID operationId,
        UUID documentId,
        long version,
        Delta delta) {
}
