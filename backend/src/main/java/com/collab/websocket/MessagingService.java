package com.collab.websocket;

import com.collab.dto.operation.DocumentOperationEvent;
import com.collab.dto.realtime.CursorBroadcast;
import com.collab.dto.realtime.DocumentDeletedMessage;
import com.collab.dto.realtime.OperationBroadcast;
import com.collab.dto.realtime.PresenceMessage;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Delivers realtime frames to clients connected to this node. Operation
 * broadcasts are de-duplicated by operation id because the same committed
 * operation can arrive through both the local after-commit listener and the
 * cross-instance Redis channel (for example after a forwarding timeout race).
 */
@Service
public class MessagingService {

    private static final long DEDUPE_WINDOW_MILLIS = 120_000L;

    private final SimpMessagingTemplate messagingTemplate;
    private final Map<UUID, Long> recentOperations = new ConcurrentHashMap<>();

    public MessagingService(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void broadcastOperation(DocumentOperationEvent event) {
        long now = System.currentTimeMillis();
        Long previous = recentOperations.putIfAbsent(event.operationId(), now);
        if (previous != null && now - previous < DEDUPE_WINDOW_MILLIS) {
            return;
        }
        messagingTemplate.convertAndSend(
                documentTopic(event.documentId()), OperationBroadcast.from(event));
    }

    public void broadcastPresence(PresenceMessage message) {
        messagingTemplate.convertAndSend(documentTopic(message.documentId()), message);
    }

    public void broadcastCursor(CursorBroadcast cursor) {
        messagingTemplate.convertAndSend(documentTopic(cursor.documentId()), cursor);
    }

    public void broadcastDocumentDeleted(UUID documentId) {
        messagingTemplate.convertAndSend(
                documentTopic(documentId), new DocumentDeletedMessage("document-deleted", documentId));
    }

    public String documentTopic(UUID documentId) {
        return "/topic/documents/" + documentId;
    }

    @Scheduled(fixedDelay = 60_000L)
    public void pruneDedupeCache() {
        long cutoff = System.currentTimeMillis() - DEDUPE_WINDOW_MILLIS;
        recentOperations.entrySet().removeIf(entry -> entry.getValue() < cutoff);
    }
}
