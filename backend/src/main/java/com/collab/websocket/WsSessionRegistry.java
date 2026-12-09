package com.collab.websocket;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory registry of authenticated STOMP sessions and the document they joined. */
@Component
public class WsSessionRegistry {

    public record WsSession(
            String sessionId,
            UUID userId,
            String displayName,
            String avatarColor,
            UUID documentId,
            Instant connectedAt) {
    }

    private final Map<String, WsSession> sessions = new ConcurrentHashMap<>();

    public Optional<WsSession> register(WsSession session) {
        WsSession previous = sessions.put(session.sessionId(), session);
        return Optional.ofNullable(previous);
    }

    public Optional<WsSession> unregister(String sessionId) {
        return Optional.ofNullable(sessions.remove(sessionId));
    }

    public Optional<WsSession> get(String sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    public List<WsSession> sessionsForDocument(UUID documentId) {
        return sessions.values().stream()
                .filter(session -> documentId.equals(session.documentId()))
                .toList();
    }

    public Collection<WsSession> all() {
        return List.copyOf(sessions.values());
    }

    public int activeConnections() {
        return sessions.size();
    }

    public long activeUsers() {
        return sessions.values().stream().map(WsSession::userId).distinct().count();
    }

    public long activeDocuments() {
        return sessions.values().stream()
                .map(WsSession::documentId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .count();
    }
}
