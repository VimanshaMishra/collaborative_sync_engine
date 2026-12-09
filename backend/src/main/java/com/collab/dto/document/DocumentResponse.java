package com.collab.dto.document;

import com.collab.dto.auth.UserResponse;
import com.collab.entity.PermissionRole;
import com.collab.ot.Delta;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DocumentResponse(
        UUID id,
        String title,
        long version,
        PermissionRole role,
        UserResponse owner,
        UserResponse lastEditedBy,
        Delta content,
        Instant createdAt,
        Instant updatedAt,
        List<CollaboratorResponse> collaborators) {
}
