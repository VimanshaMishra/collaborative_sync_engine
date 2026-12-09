package com.collab.dto.realtime;

import com.collab.ot.Delta;

import java.util.UUID;

public record ResyncMessage(
        String type,
        UUID documentId,
        long version,
        Delta content) {
}
