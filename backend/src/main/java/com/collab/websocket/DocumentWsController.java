package com.collab.websocket;

import com.collab.config.CollabProperties;
import com.collab.dto.document.DocumentResponse;
import com.collab.dto.operation.OperationCommand;
import com.collab.dto.realtime.ClientOperationMessage;
import com.collab.dto.realtime.CursorRequest;
import com.collab.dto.realtime.InitMessage;
import com.collab.dto.realtime.PresenceUser;
import com.collab.entity.PermissionRole;
import com.collab.exception.ApiException;
import com.collab.exception.BadRequestException;
import com.collab.exception.ForbiddenException;
import com.collab.exception.UnauthorizedException;
import com.collab.metrics.CollabMetrics;
import com.collab.security.UserPrincipal;
import com.collab.service.DocumentService;
import com.collab.service.PermissionService;
import com.collab.util.AvatarColors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Controller;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * STOMP application endpoints for a document room:
 *
 * <pre>
 * /app/documents/{id}/join       subscribe to the document and receive init
 * /app/documents/{id}/operation  submit an edit
 * /app/documents/{id}/cursor     broadcast a selection
 * /app/documents/{id}/heartbeat  refresh presence TTL
 * /app/documents/{id}/leave      leave the room without closing the socket
 * </pre>
 */
@Controller
public class DocumentWsController {

    private static final Logger log = LoggerFactory.getLogger(DocumentWsController.class);
    private static final String APP_DOCUMENT_PREFIX = "/app/documents/";

    private final DocumentService documentService;
    private final PermissionService permissionService;
    private final PresenceService presenceService;
    private final WsSessionRegistry sessionRegistry;
    private final OperationCoordinator operationCoordinator;
    private final AckDispatcher ackDispatcher;
    private final CollabProperties properties;
    private final CollabMetrics metrics;

    public DocumentWsController(DocumentService documentService,
                                PermissionService permissionService,
                                PresenceService presenceService,
                                WsSessionRegistry sessionRegistry,
                                OperationCoordinator operationCoordinator,
                                AckDispatcher ackDispatcher,
                                CollabProperties properties,
                                CollabMetrics metrics) {
        this.documentService = documentService;
        this.permissionService = permissionService;
        this.presenceService = presenceService;
        this.sessionRegistry = sessionRegistry;
        this.operationCoordinator = operationCoordinator;
        this.ackDispatcher = ackDispatcher;
        this.properties = properties;
        this.metrics = metrics;
    }

    @MessageMapping("/documents/{documentId}/join")
    public void join(@DestinationVariable UUID documentId, SimpMessageHeaderAccessor headers) {
        UserPrincipal user = requireUser(headers);
        String sessionId = requireSession(headers);
        metrics.inboundMessage("join");
        DocumentResponse document = documentService.get(user.id(), documentId);

        sessionRegistry.get(sessionId).ifPresent(previous -> {
            if (!documentId.equals(previous.documentId())) {
                presenceService.leave(previous.documentId(), sessionId);
            }
        });
        sessionRegistry.register(new WsSessionRegistry.WsSession(
                sessionId,
                user.id(),
                user.displayName(),
                AvatarColors.forId(user.id()),
                documentId,
                Instant.now()));

        List<PresenceUser> users = presenceService.join(documentId, user, sessionId);
        ackDispatcher.sendInit(user.id(), sessionId, new InitMessage(
                "init",
                documentId,
                document.version(),
                document.content(),
                users,
                sessionId));
    }

    @MessageMapping("/documents/{documentId}/operation")
    public void operation(@DestinationVariable UUID documentId,
                          @Payload ClientOperationMessage message,
                          SimpMessageHeaderAccessor headers) {
        UserPrincipal user = requireUser(headers);
        String sessionId = requireSession(headers);
        requireJoined(documentId, sessionId);
        metrics.inboundMessage("operation");
        validateOperation(message);
        permissionService.requireEdit(user.id(), documentId);

        String clientId = message.clientId() == null || message.clientId().isBlank()
                ? sessionId
                : message.clientId().trim();
        if (clientId.length() > 100) {
            throw new BadRequestException("clientId must be at most 100 characters");
        }

        operationCoordinator.submit(new OperationCommand(
                documentId,
                user.id(),
                message.operationId(),
                clientId,
                message.baseVersion(),
                message.delta(),
                properties.nodeId(),
                sessionId));
    }

    @MessageMapping("/documents/{documentId}/cursor")
    public void cursor(@DestinationVariable UUID documentId,
                       @Payload CursorRequest request,
                       SimpMessageHeaderAccessor headers) {
        UserPrincipal user = requireUser(headers);
        String sessionId = requireSession(headers);
        requireJoined(documentId, sessionId);
        metrics.inboundMessage("cursor");
        presenceService.cursor(documentId, user, sessionId, request.index(), request.length());
    }

    @MessageMapping("/documents/{documentId}/heartbeat")
    public void heartbeat(@DestinationVariable UUID documentId, SimpMessageHeaderAccessor headers) {
        UserPrincipal user = requireUser(headers);
        String sessionId = requireSession(headers);
        requireJoined(documentId, sessionId);
        metrics.inboundMessage("heartbeat");
        presenceService.heartbeat(documentId, user, sessionId);
    }

    @MessageMapping("/documents/{documentId}/leave")
    public void leave(@DestinationVariable UUID documentId, SimpMessageHeaderAccessor headers) {
        String sessionId = requireSession(headers);
        metrics.inboundMessage("leave");
        sessionRegistry.unregister(sessionId);
        presenceService.leave(documentId, sessionId);
    }

    @MessageExceptionHandler(ApiException.class)
    public void handleApiException(ApiException exception, Message<?> message) {
        SimpMessageHeaderAccessor headers = accessor(message);
        if (headers == null) {
            return;
        }
        UserPrincipal user = principal(headers);
        String sessionId = headers.getSessionId();
        if (user == null || sessionId == null) {
            return;
        }
        ackDispatcher.sendApiError(user.id(), sessionId, documentId(headers.getDestination()), exception);
    }

    @MessageExceptionHandler(MessageConversionException.class)
    public void handleMalformedMessage(MessageConversionException exception, Message<?> message) {
        log.warn("Rejected malformed WebSocket message: {}", exception.getMessage());
        SimpMessageHeaderAccessor headers = accessor(message);
        if (headers == null) {
            return;
        }
        UserPrincipal user = principal(headers);
        if (user == null || headers.getSessionId() == null) {
            return;
        }
        ackDispatcher.sendError(user.id(), headers.getSessionId(), "BAD_REQUEST",
                "Malformed message payload", null);
    }

    @MessageExceptionHandler(Exception.class)
    public void handleUnexpected(Exception exception, Message<?> message) {
        log.error("Unhandled WebSocket message exception", exception);
        SimpMessageHeaderAccessor headers = accessor(message);
        if (headers == null) {
            return;
        }
        UserPrincipal user = principal(headers);
        if (user == null || headers.getSessionId() == null) {
            return;
        }
        ackDispatcher.sendError(user.id(), headers.getSessionId(), "INTERNAL_ERROR",
                "An unexpected error occurred", null);
    }

    private void validateOperation(ClientOperationMessage message) {
        if (message == null || message.operationId() == null || message.delta() == null) {
            throw new BadRequestException("operationId and delta are required");
        }
        if (message.baseVersion() < 1) {
            throw new BadRequestException("baseVersion must be at least 1");
        }
        if (message.delta().isEmpty() || message.delta().isNoOp()) {
            throw new BadRequestException("Operation does not change the document");
        }
    }

    private WsSessionRegistry.WsSession requireJoined(UUID documentId, String sessionId) {
        WsSessionRegistry.WsSession session = sessionRegistry.get(sessionId)
                .orElseThrow(() -> new ForbiddenException("Join the document before sending messages"));
        if (!documentId.equals(session.documentId())) {
            throw new ForbiddenException("This session has not joined the document");
        }
        return session;
    }

    private UserPrincipal requireUser(SimpMessageHeaderAccessor headers) {
        UserPrincipal user = principal(headers);
        if (user == null) {
            throw new UnauthorizedException("Authentication required");
        }
        return user;
    }

    private String requireSession(SimpMessageHeaderAccessor headers) {
        String sessionId = headers.getSessionId();
        if (sessionId == null) {
            throw new UnauthorizedException("Session is not available");
        }
        return sessionId;
    }

    private UserPrincipal principal(SimpMessageHeaderAccessor headers) {
        return headers.getUser() instanceof UserPrincipal user ? user : null;
    }

    private SimpMessageHeaderAccessor accessor(Message<?> message) {
        return MessageHeaderAccessor.getAccessor(message, SimpMessageHeaderAccessor.class);
    }

    private UUID documentId(String destination) {
        if (destination == null || !destination.startsWith(APP_DOCUMENT_PREFIX)) {
            return null;
        }
        String remainder = destination.substring(APP_DOCUMENT_PREFIX.length());
        int slash = remainder.indexOf('/');
        String id = slash >= 0 ? remainder.substring(0, slash) : remainder;
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
