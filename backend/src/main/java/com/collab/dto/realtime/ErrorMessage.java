package com.collab.dto.realtime;

import java.util.UUID;

public record ErrorMessage(
        String type,
        String code,
        String message,
        Long currentVersion) {

    public static ErrorMessage of(String code, String message, Long currentVersion) {
        return new ErrorMessage("error", code, message, currentVersion);
    }
}
