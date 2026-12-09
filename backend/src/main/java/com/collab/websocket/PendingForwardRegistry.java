package com.collab.websocket;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Tracks operations that were forwarded to another node. If the remote node
 * does not confirm in time (or its Redis messages are lost), the origin node
 * processes the operation locally. Database idempotency on operation id makes
 * the fallback safe even when both nodes applied the same operation.
 */
@Component
public class PendingForwardRegistry {

    private static final Logger log = LoggerFactory.getLogger(PendingForwardRegistry.class);

    private final Map<UUID, ScheduledFuture<?>> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "collab-forward-timeout");
        thread.setDaemon(true);
        return thread;
    });

    public void register(UUID operationId, long timeoutMillis, Runnable onTimeout) {
        ScheduledFuture<?> future = scheduler.schedule(() -> {
            if (pending.remove(operationId) != null) {
                log.warn("Forwarded operation {} timed out; processing locally", operationId);
                try {
                    onTimeout.run();
                } catch (RuntimeException exception) {
                    log.error("Local fallback for operation {} failed", operationId, exception);
                }
            }
        }, timeoutMillis, TimeUnit.MILLISECONDS);
        ScheduledFuture<?> previous = pending.put(operationId, future);
        if (previous != null) {
            previous.cancel(false);
        }
    }

    /** Returns true when the operation was still pending and is now completed. */
    public boolean complete(UUID operationId) {
        ScheduledFuture<?> future = pending.remove(operationId);
        if (future == null) {
            return false;
        }
        future.cancel(false);
        return true;
    }

    public boolean isPending(UUID operationId) {
        return pending.containsKey(operationId);
    }

    public int size() {
        return pending.size();
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
    }
}
