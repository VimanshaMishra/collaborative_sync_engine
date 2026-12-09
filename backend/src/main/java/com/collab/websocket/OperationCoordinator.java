package com.collab.websocket;

import com.collab.config.CollabProperties;
import com.collab.dto.operation.OperationCommand;
import com.collab.dto.operation.OperationResult;
import com.collab.dto.realtime.AckMessage;
import com.collab.dto.realtime.DistributedAck;
import com.collab.dto.realtime.RouteError;
import com.collab.dto.realtime.RouteRequest;
import com.collab.exception.ApiException;
import com.collab.exception.ResyncRequiredException;
import com.collab.metrics.CollabMetrics;
import com.collab.redis.RedisChannels;
import com.collab.redis.RedisPublisher;
import com.collab.routing.NodeRegistry;
import com.collab.service.OperationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

/**
 * Decides where an edit is processed.
 *
 * <p>Consistent hashing selects a preferred node, which keeps one document's
 * work on one instance. If the preferred node is not this node, the operation
 * is forwarded over Redis. A timeout fallback processes it locally; PostgreSQL
 * row locking plus the unique operation id keep that fallback idempotent. If
 * Redis is unavailable the operation is simply processed locally.</p>
 */
@Service
public class OperationCoordinator {

    private static final Logger log = LoggerFactory.getLogger(OperationCoordinator.class);
    private static final long FORWARD_TIMEOUT_MILLIS = 4_000L;

    private final CollabProperties properties;
    private final NodeRegistry nodeRegistry;
    private final RedisPublisher redisPublisher;
    private final OperationService operationService;
    private final AckDispatcher ackDispatcher;
    private final PendingForwardRegistry pendingForwardRegistry;
    private final CollabMetrics metrics;

    public OperationCoordinator(CollabProperties properties,
                                NodeRegistry nodeRegistry,
                                RedisPublisher redisPublisher,
                                OperationService operationService,
                                AckDispatcher ackDispatcher,
                                PendingForwardRegistry pendingForwardRegistry,
                                CollabMetrics metrics) {
        this.properties = properties;
        this.nodeRegistry = nodeRegistry;
        this.redisPublisher = redisPublisher;
        this.operationService = operationService;
        this.ackDispatcher = ackDispatcher;
        this.pendingForwardRegistry = pendingForwardRegistry;
        this.metrics = metrics;
    }

    public void submit(OperationCommand command) {
        String target = nodeRegistry.routeTarget(command.documentId());
        if (target.equals(properties.nodeId()) || !properties.routing().enabled()) {
            processLocally(command);
            return;
        }

        RouteRequest request = new RouteRequest(
                command.documentId(),
                command.userId(),
                command.operationId(),
                command.clientId(),
                command.baseVersion(),
                command.delta(),
                command.originNode(),
                command.originSessionId());
        boolean published = redisPublisher.publish(RedisChannels.routeChannel(target), request);
        if (!published) {
            log.warn("Could not forward operation {} to {}; processing locally",
                    command.operationId(), target);
            processLocally(command);
            return;
        }
        pendingForwardRegistry.register(
                command.operationId(),
                FORWARD_TIMEOUT_MILLIS,
                () -> processLocally(command));
    }

    /** Runs on the node that owns the document after a forwarded request. */
    public void processForwarded(RouteRequest request) {
        OperationCommand command = new OperationCommand(
                request.documentId(),
                request.userId(),
                request.operationId(),
                request.clientId(),
                request.baseVersion(),
                request.delta(),
                request.originNode(),
                request.originSessionId());
        long startedAt = System.nanoTime();
        try {
            OperationResult result = applyWithDuplicateRetry(command);
            recordResult(result, startedAt);
            if (request.originNode() != null && !nodeRegistry.isSelf(request.originNode())) {
                redisPublisher.publish(RedisChannels.ACKS, new DistributedAck(
                        request.originNode(),
                        request.originSessionId(),
                        request.userId(),
                        request.operationId(),
                        request.documentId(),
                        result.version(),
                        result.delta()));
            }
        } catch (ApiException exception) {
            metrics.operationFailed();
            publishRouteError(request, exception.getCode(), exception.getMessage(),
                    exception instanceof ResyncRequiredException resync ? resync.getCurrentVersion() : null);
        } catch (RuntimeException exception) {
            metrics.operationFailed();
            log.error("Forwarded operation {} failed on node {}", request.operationId(),
                    properties.nodeId(), exception);
            publishRouteError(request, "INTERNAL_ERROR", "Operation processing failed", null);
        }
    }

    public void processLocally(OperationCommand command) {
        long startedAt = System.nanoTime();
        try {
            OperationResult result = applyWithDuplicateRetry(command);
            recordResult(result, startedAt);
            ackDispatcher.sendAck(command.userId(), command.originSessionId(), new AckMessage(
                    "ack", command.operationId(), result.version(), result.delta()));
        } catch (ApiException exception) {
            metrics.operationFailed();
            ackDispatcher.sendApiError(
                    command.userId(), command.originSessionId(), command.documentId(), exception);
        } catch (RuntimeException exception) {
            metrics.operationFailed();
            log.error("Operation {} failed locally", command.operationId(), exception);
            ackDispatcher.sendError(command.userId(), command.originSessionId(),
                    "INTERNAL_ERROR", "Operation processing failed", null);
        }
    }

    private void recordResult(OperationResult result, long startedAt) {
        if (result.duplicate()) {
            metrics.operationDuplicate();
        } else {
            metrics.operationAccepted(Duration.ofNanos(System.nanoTime() - startedAt));
        }
    }

    private OperationResult applyWithDuplicateRetry(OperationCommand command) {
        try {
            return operationService.apply(command);
        } catch (DataIntegrityViolationException exception) {
            // A concurrent fallback may have committed the same operation id
            // first. Retrying in a fresh transaction resolves to the duplicate
            // path and returns the already accepted transformed delta.
            log.info("Operation {} raced with a concurrent application; retrying idempotently",
                    command.operationId());
            return operationService.apply(command);
        }
    }

    private void publishRouteError(RouteRequest request, String code, String message, Long currentVersion) {
        redisPublisher.publish(RedisChannels.ROUTE_ERRORS, new RouteError(
                request.originNode(),
                request.originSessionId(),
                request.userId(),
                request.operationId(),
                request.documentId(),
                code,
                message,
                currentVersion));
    }

    public UUID documentIdOf(OperationCommand command) {
        return command.documentId();
    }
}
