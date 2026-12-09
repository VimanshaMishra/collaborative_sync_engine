package com.collab.dto.version;

import com.collab.dto.auth.UserResponse;

import java.time.Instant;
import java.util.UUID;

public record VersionSummary(
        UUID id,
        long version,
        String label,
        UserResponse createdBy,
        Instant createdAt) {
}
