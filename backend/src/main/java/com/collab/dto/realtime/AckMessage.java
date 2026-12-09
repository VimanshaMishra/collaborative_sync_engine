package com.collab.dto.realtime;

import com.collab.ot.Delta;

import java.util.UUID;

public record AckMessage(
        String type,
        UUID operationId,
        long version,
        Delta delta) {
}
