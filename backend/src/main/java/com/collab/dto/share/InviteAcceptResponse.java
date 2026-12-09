package com.collab.dto.share;

import com.collab.entity.PermissionRole;

import java.util.UUID;

public record InviteAcceptResponse(
        UUID documentId,
        String title,
        PermissionRole role) {
}
