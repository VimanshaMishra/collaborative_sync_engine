package com.collab.metrics;

import com.collab.entity.OutboxEvent;
import com.collab.repository.OutboxRepository;
import com.collab.websocket.PresenceService;
import com.collab.websocket.WsSessionRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Application metrics exposed through /actuator/prometheus. JVM, HTTP, Kafka
 * client, and connection-pool metrics are supplied automatically by Spring
 * Boot/Micrometer; these are the collaboration-specific signals.
 */
@Component
public class CollabMetrics {

    private final Counter operationsAccepted;
    private final Counter operationsDuplicate;
    private final Counter operationsFailed;
    private final Counter kafkaEventsConsumed;
    private final Timer operationLatency;
    private final MeterRegistry registry;
    private final AtomicInteger redisUp = new AtomicInteger(1);
    private final AtomicInteger kafkaUp = new AtomicInteger(1);

    public CollabMetrics(MeterRegistry registry,
                         WsSessionRegistry sessionRegistry,
                         PresenceService presenceService,
                         OutboxRepository outboxRepository) {
        this.registry = registry;
        this.operationsAccepted = Counter.builder("collab.operations")
                .tag("result", "accepted")
                .description("Operations accepted and committed")
                .register(registry);
        this.operationsDuplicate = Counter.builder("collab.operations")
                .tag("result", "duplicate")
                .description("Idempotent duplicate operations")
                .register(registry);
        this.operationsFailed = Counter.builder("collab.operations")
                .tag("result", "failed")
                .description("Operations rejected or failed")
                .register(registry);
        this.kafkaEventsConsumed = Counter.builder("collab.kafka.events.consumed")
                .description("Durable document events consumed from Kafka")
                .register(registry);
        this.operationLatency = Timer.builder("collab.operation.latency")
                .description("Time to validate, transform, and commit an operation")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);

        Gauge.builder("collab.ws.connections", sessionRegistry,
                        value -> (double) value.activeConnections())
                .description("Open WebSocket sessions on this node")
                .register(registry);
        Gauge.builder("collab.users.active", sessionRegistry,
                        value -> (double) value.activeUsers())
                .description("Distinct users connected to this node")
                .register(registry);
        Gauge.builder("collab.documents.active", sessionRegistry,
                        value -> (double) value.activeDocuments())
                .description("Distinct documents open on this node")
                .register(registry);
        Gauge.builder("collab.presence.sessions", presenceService,
                        value -> (double) value.activePresenceSessions())
                .description("Presence sessions mirrored on this node")
                .register(registry);
        Gauge.builder("collab.redis.up", redisUp, AtomicInteger::get)
                .description("1 when the last Redis heartbeat/operation succeeded")
                .register(registry);
        Gauge.builder("collab.kafka.up", kafkaUp, AtomicInteger::get)
                .description("1 when the last Kafka send/consume succeeded")
                .register(registry);
        Gauge.builder("collab.outbox.pending", outboxRepository, repository -> {
                    try {
                        return (double) repository.countByStatus(OutboxEvent.Status.PENDING);
                    } catch (RuntimeException exception) {
                        return -1d;
                    }
                })
                .description("Outbox rows waiting to be published to Kafka")
                .register(registry);
    }

    public void operationAccepted(Duration duration) {
        operationsAccepted.increment();
        operationLatency.record(duration);
    }

    public void operationDuplicate() {
        operationsDuplicate.increment();
    }

    public void operationFailed() {
        operationsFailed.increment();
    }

    public void kafkaEventConsumed() {
        kafkaEventsConsumed.increment();
    }

    public void inboundMessage(String type) {
        Counter.builder("collab.ws.messages")
                .tag("direction", "inbound")
                .tag("type", type)
                .register(registry)
                .increment();
    }

    public void setRedisUp(boolean up) {
        redisUp.set(up ? 1 : 0);
    }

    public void setKafkaUp(boolean up) {
        kafkaUp.set(up ? 1 : 0);
    }
}
