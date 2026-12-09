package com.collab.dto.realtime;

import java.util.UUID;

public record DocumentDeletedMessage(
        String type,
        UUID documentId) {
}
