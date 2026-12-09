package com.collab.dto.realtime;

import java.time.Instant;
import java.util.UUID;

public record PresenceUser(
        UUID userId,
        String displayName,
        String avatarColor,
        String sessionId,
        Instant joinedAt) {
}
