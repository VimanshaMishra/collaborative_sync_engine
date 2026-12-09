package com.collab.dto.document;

import com.collab.entity.PermissionRole;

import java.time.Instant;
import java.util.UUID;

public record CollaboratorResponse(
        UUID userId,
        String email,
        String username,
        String displayName,
        String avatarColor,
        PermissionRole role,
        Instant lastAccessedAt) {
}
