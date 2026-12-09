package com.collab.dto.realtime;

import jakarta.validation.constraints.PositiveOrZero;

public record CursorRequest(
        @PositiveOrZero int index,
        @PositiveOrZero int length) {
}
