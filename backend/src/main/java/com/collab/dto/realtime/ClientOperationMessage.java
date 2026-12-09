package com.collab.dto.realtime;

import com.collab.ot.Delta;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.UUID;

public record ClientOperationMessage(
        @NotNull UUID operationId,
        @PositiveOrZero long baseVersion,
        @NotNull Delta delta,
        String clientId) {
}
