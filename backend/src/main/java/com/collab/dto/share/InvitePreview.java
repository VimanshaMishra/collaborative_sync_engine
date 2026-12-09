package com.collab.dto.share;

import com.collab.entity.PermissionRole;

import java.time.Instant;
import java.util.UUID;

public record InvitePreview(
        UUID documentId,
        String title,
        PermissionRole role,
        Instant expiresAt,
        boolean alreadyCollaborator) {
}
