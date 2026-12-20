package com.collab.dto.operation;

import java.util.UUID;

public record DocumentDeletedEvent(UUID documentId, String originNode) {}
