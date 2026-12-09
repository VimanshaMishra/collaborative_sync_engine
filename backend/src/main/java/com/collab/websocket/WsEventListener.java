package com.collab.websocket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/** Removes presence and session state when a STOMP connection closes. */
@Component
public class WsEventListener {

    private static final Logger log = LoggerFactory.getLogger(WsEventListener.class);

    private final WsSessionRegistry sessionRegistry;
    private final PresenceService presenceService;

    public WsEventListener(WsSessionRegistry sessionRegistry, PresenceService presenceService) {
        this.sessionRegistry = sessionRegistry;
        this.presenceService = presenceService;
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        String sessionId = event.getSessionId();
        sessionRegistry.unregister(sessionId).ifPresent(session -> {
            presenceService.leave(session.documentId(), sessionId);
            log.debug("WebSocket session {} for user {} disconnected from document {}",
                    sessionId, session.userId(), session.documentId());
        });
    }
}
