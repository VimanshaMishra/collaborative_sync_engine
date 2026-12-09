package com.collab.websocket;

import com.collab.dto.realtime.AckMessage;
import com.collab.dto.realtime.ErrorMessage;
import com.collab.dto.realtime.InitMessage;
import com.collab.dto.realtime.ResyncMessage;
import com.collab.exception.ApiException;
import com.collab.exception.ResyncRequiredException;
import com.collab.service.DocumentStateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Sends session-scoped frames to the user queues used by the browser client. */
@Service
public class AckDispatcher {

    private static final Logger log = LoggerFactory.getLogger(AckDispatcher.class);

    private final SimpMessagingTemplate messagingTemplate;
    private final DocumentStateService documentStateService;

    public AckDispatcher(SimpMessagingTemplate messagingTemplate, DocumentStateService documentStateService) {
        this.messagingTemplate = messagingTemplate;
        this.documentStateService = documentStateService;
    }

    public void sendInit(UUID userId, String sessionId, InitMessage message) {
        send(userId, sessionId, "/queue/init", message);
    }

    public void sendAck(UUID userId, String sessionId, AckMessage message) {
        send(userId, sessionId, "/queue/ack", message);
    }

    public void sendError(UUID userId, String sessionId, ErrorMessage message) {
        send(userId, sessionId, "/queue/errors", message);
    }

    public void sendResync(UUID userId, String sessionId, ResyncMessage message) {
        send(userId, sessionId, "/queue/resync", message);
    }

    /**
     * Sends a structured error. Resync errors additionally carry the current
     * document state so the browser can recover without an extra REST call.
     */
    public void sendApiError(UUID userId, String sessionId, UUID documentId, ApiException exception) {
        Long currentVersion = exception instanceof ResyncRequiredException resync
                ? resync.getCurrentVersion()
                : null;
        if (exception instanceof ResyncRequiredException && documentId != null) {
            try {
                DocumentStateService.State state = documentStateService.load(documentId);
                sendResync(userId, sessionId, new ResyncMessage(
                        "resync", documentId, state.version(), state.content()));
                currentVersion = state.version();
            } catch (RuntimeException loadFailure) {
                log.warn("Could not load state for resync of {}: {}", documentId, loadFailure.getMessage());
            }
        }
        sendError(userId, sessionId, ErrorMessage.of(exception.getCode(), exception.getMessage(), currentVersion));
    }

    public void sendError(UUID userId, String sessionId, String code, String message, Long currentVersion) {
        sendError(userId, sessionId, ErrorMessage.of(code, message, currentVersion));
    }

    private void send(UUID userId, String sessionId, String destination, Object payload) {
        if (userId == null || sessionId == null) {
            return;
        }
        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId(sessionId);
        headers.setLeaveMutable(true);
        messagingTemplate.convertAndSendToUser(
                userId.toString(), destination, payload, headers.getMessageHeaders());
    }
}
