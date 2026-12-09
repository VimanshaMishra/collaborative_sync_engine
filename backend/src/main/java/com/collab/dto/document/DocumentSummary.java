package com.collab.dto.document;

import com.collab.entity.PermissionRole;
import com.collab.dto.auth.UserResponse;

import java.time.Instant;
import java.util.UUID;

public record DocumentSummary(
        UUID id,
        String title,
        long version,
        PermissionRole role,
        UserResponse owner,
        Instant createdAt,
        Instant updatedAt,
        Instant lastAccessedAt,
        boolean shared) {
}
