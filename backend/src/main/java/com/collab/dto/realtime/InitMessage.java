package com.collab.dto.realtime;

import com.collab.ot.Delta;

import java.util.UUID;

public record InitMessage(
        String type,
        UUID documentId,
        long version,
        Delta content,
        java.util.List<PresenceUser> users,
        String sessionId) {
}
