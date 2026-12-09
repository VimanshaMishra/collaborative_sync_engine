package com.collab.exception;

import org.springframework.http.HttpStatus;

/**
 * Raised when a client's operation is based on a version that is no longer
 * available in the retained history. The client must fetch a fresh state.
 */
public class ResyncRequiredException extends ApiException {

    private final long currentVersion;

    public ResyncRequiredException(long currentVersion, String message) {
        super(HttpStatus.CONFLICT, "RESYNC_REQUIRED", message);
        this.currentVersion = currentVersion;
    }

    public long getCurrentVersion() {
        return currentVersion;
    }
}
