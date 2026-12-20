package com.collab.redis;

import com.collab.dto.operation.DocumentDeletedEvent;
import com.collab.config.CollabProperties;
import com.collab.dto.operation.DocumentOperationEvent;
import com.collab.dto.realtime.AckMessage;
import com.collab.dto.realtime.CursorBroadcast;
import com.collab.dto.realtime.DistributedAck;
import com.collab.dto.realtime.PresenceMessage;
import com.collab.dto.realtime.RouteError;
import com.collab.dto.realtime.RouteRequest;
import com.collab.exception.ResyncRequiredException;
import com.collab.websocket.AckDispatcher;
import com.collab.websocket.MessagingService;
import com.collab.websocket.OperationCoordinator;
import com.collab.websocket.PendingForwardRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Single Redis pub/sub entry point for cross-instance realtime traffic.
 * Message handling is defensive: a malformed or unrelated frame is logged and
 * dropped, never allowed to break the listener thread.
 */
@Component
public class RealtimeRedisListener implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RealtimeRedisListener.class);

    private final ObjectMapper objectMapper;
    private final CollabProperties properties;
    private final MessagingService messagingService;
    private final OperationCoordinator operationCoordinator;
    private final AckDispatcher ackDispatcher;
    private final PendingForwardRegistry pendingForwardRegistry;

    public RealtimeRedisListener(ObjectMapper objectMapper,
                                 CollabProperties properties,
                                 MessagingService messagingService,
                                 OperationCoordinator operationCoordinator,
                                 AckDispatcher ackDispatcher,
                                 PendingForwardRegistry pendingForwardRegistry) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.messagingService = messagingService;
        this.operationCoordinator = operationCoordinator;
        this.ackDispatcher = ackDispatcher;
        this.pendingForwardRegistry = pendingForwardRegistry;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            if (channel.equals(RedisChannels.DOCUMENT_EVENTS)) {
                handleOperation(objectMapper.readValue(payload, DocumentOperationEvent.class));
            } else if (channel.equals(RedisChannels.DELETIONS)) {
                DocumentDeletedEvent deleted = objectMapper.readValue(payload, DocumentDeletedEvent.class);
                if (!properties.nodeId().equals(deleted.originNode())) {
                    messagingService.broadcastDocumentDeleted(deleted.documentId());
                }
            } else if (channel.equals(RedisChannels.PRESENCE)) {
                PresenceMessage presence = objectMapper.readValue(payload, PresenceMessage.class);
                if (!properties.nodeId().equals(presence.originNode())) {
                    messagingService.broadcastPresence(presence);
                }
            } else if (channel.equals(RedisChannels.CURSORS)) {
                CursorBroadcast cursor = objectMapper.readValue(payload, CursorBroadcast.class);
                if (!properties.nodeId().equals(cursor.originNode())) {
                    messagingService.broadcastCursor(cursor);
                }
            } else if (channel.equals(RedisChannels.ACKS)) {
                handleDistributedAck(objectMapper.readValue(payload, DistributedAck.class));
            } else if (channel.equals(RedisChannels.ROUTE_ERRORS)) {
                handleRouteError(objectMapper.readValue(payload, RouteError.class));
            } else if (channel.equals(RedisChannels.routeChannel(properties.nodeId()))) {
                operationCoordinator.processForwarded(objectMapper.readValue(payload, RouteRequest.class));
            }
        } catch (Exception exception) {
            log.warn("Ignoring bad Redis message on {}: {}", channel, exception.getMessage());
        }
    }

    private void handleOperation(DocumentOperationEvent event) {
        if (properties.nodeId().equals(event.processedByNode())) {
            return; // This node already delivered it locally after commit.
        }
        messagingService.broadcastOperation(event);
        if (properties.nodeId().equals(event.originNode())
                && pendingForwardRegistry.complete(event.operationId())) {
            ackDispatcher.sendAck(event.userId(), event.originSessionId(), new AckMessage(
                    "ack", event.operationId(), event.version(), event.delta()));
        }
    }

    private void handleDistributedAck(DistributedAck ack) {
        if (!properties.nodeId().equals(ack.originNode())) {
            return;
        }
        if (pendingForwardRegistry.complete(ack.operationId())) {
            ackDispatcher.sendAck(ack.userId(), ack.originSessionId(), new AckMessage(
                    "ack", ack.operationId(), ack.version(), ack.delta()));
        }
    }

    private void handleRouteError(RouteError error) {
        if (!properties.nodeId().equals(error.originNode())) {
            return;
        }
        pendingForwardRegistry.complete(error.operationId());
        if ("RESYNC_REQUIRED".equals(error.code()) && error.currentVersion() != null) {
            ackDispatcher.sendApiError(error.userId(), error.originSessionId(), error.documentId(),
                    new ResyncRequiredException(error.currentVersion(), error.message()));
        } else {
            ackDispatcher.sendError(error.userId(), error.originSessionId(), error.code(),
                    error.message(), error.currentVersion());
        }
    }
}
