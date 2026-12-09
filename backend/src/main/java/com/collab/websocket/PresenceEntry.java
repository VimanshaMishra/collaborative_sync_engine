package com.collab.websocket;

import com.collab.dto.realtime.PresenceUser;

import java.time.Instant;

/** Redis/local presence value: public user info plus an expiry timestamp. */
public record PresenceEntry(PresenceUser user, Instant expiresAt) {
}
