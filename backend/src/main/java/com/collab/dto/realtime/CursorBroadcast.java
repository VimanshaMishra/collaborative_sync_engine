package com.collab.dto.realtime;

import java.util.UUID;

public record CursorBroadcast(
        String type,
        UUID documentId,
        UUID userId,
        String displayName,
        String avatarColor,
        String sessionId,
        int index,
        int length,
        String originNode) {
}
