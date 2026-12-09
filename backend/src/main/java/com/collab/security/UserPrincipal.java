package com.collab.security;

import java.security.Principal;
import java.util.UUID;

/**
 * Lightweight authenticated principal carried in JWT claims and WebSocket
 * sessions. It intentionally avoids a database lookup on every request.
 */
public record UserPrincipal(UUID id, String email, String username, String displayName) implements Principal {

    @Override
    public String getName() {
        return id.toString();
    }
}
