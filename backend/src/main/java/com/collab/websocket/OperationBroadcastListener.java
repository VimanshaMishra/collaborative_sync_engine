package com.collab.websocket;

import com.collab.dto.operation.DocumentDeletedEvent;
import com.collab.config.CollabProperties;
import com.collab.dto.operation.DocumentOperationEvent;
import com.collab.dto.operation.OperationAcceptedEvent;
import com.collab.redis.RedisChannels;
import com.collab.redis.RedisPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Runs after the edit transaction commits, so clients never observe an
 * operation that later rolls back. The processing node broadcasts to its own
 * sessions immediately and publishes the event for every other node. The Redis
 * listener skips events processed by this node to avoid duplicate delivery.
 */
@Component
public class OperationBroadcastListener {

    private static final Logger log = LoggerFactory.getLogger(OperationBroadcastListener.class);

    private final MessagingService messagingService;
    private final RedisPublisher redisPublisher;
    private final CollabProperties properties;

    public OperationBroadcastListener(MessagingService messagingService,
                                      RedisPublisher redisPublisher,
                                      CollabProperties properties) {
        this.messagingService = messagingService;
        this.redisPublisher = redisPublisher;
        this.properties = properties;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOperationAccepted(OperationAcceptedEvent accepted) {
        DocumentOperationEvent event = new DocumentOperationEvent(
                accepted.operationId(),
                accepted.documentId(),
                accepted.version(),
                accepted.operationId(),
                accepted.clientId(),
                accepted.userId(),
                accepted.baseVersion(),
                accepted.delta(),
                accepted.baseLength(),
                accepted.resultLength(),
                accepted.originNode(),
                accepted.originSessionId(),
                properties.nodeId(),
                accepted.timestamp());
        messagingService.broadcastOperation(event);
        boolean published = redisPublisher.publish(RedisChannels.DOCUMENT_EVENTS, event);
        if (!published) {
            log.warn("Operation {} committed but could not be published to other nodes",
                    accepted.operationId());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDocumentDeleted(DocumentDeletedEvent event) {
        messagingService.broadcastDocumentDeleted(event.documentId());
        redisPublisher.publish(RedisChannels.DELETIONS, event);
    }
}
