package com.collab.dto.realtime;

import java.util.List;
import java.util.UUID;

public record PresenceMessage(
        String type,
        UUID documentId,
        List<PresenceUser> users,
        String originNode) {
}
