package com.collab.dto.version;

import com.collab.ot.Delta;

import java.time.Instant;
import java.util.UUID;

public record VersionDetail(
        UUID id,
        long version,
        String label,
        Delta content,
        Instant createdAt) {
}
