package com.collab.dto.share;

import com.collab.dto.document.CollaboratorResponse;

import java.time.Instant;

public record ShareResponse(
        String type,
        CollaboratorResponse collaborator,
        String inviteToken,
        String inviteUrl,
        Instant expiresAt) {
}
