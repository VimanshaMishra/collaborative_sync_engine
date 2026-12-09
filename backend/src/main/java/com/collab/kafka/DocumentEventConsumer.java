package com.collab.kafka;

import com.collab.config.CollabProperties;
import com.collab.dto.operation.DocumentOperationEvent;
import com.collab.metrics.CollabMetrics;
import com.collab.service.SnapshotService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Durable event consumer. Its main responsibility is to materialize periodic
 * snapshots from the operation stream. Snapshot creation is idempotent, which
 * makes at-least-once Kafka delivery safe.
 */
@Component
@ConditionalOnProperty(prefix = "collab.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DocumentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(DocumentEventConsumer.class);

    private final ObjectMapper objectMapper;
    private final SnapshotService snapshotService;
    private final CollabProperties properties;
    private final CollabMetrics metrics;

    public DocumentEventConsumer(ObjectMapper objectMapper,
                                 SnapshotService snapshotService,
                                 CollabProperties properties,
                                 CollabMetrics metrics) {
        this.objectMapper = objectMapper;
        this.snapshotService = snapshotService;
        this.properties = properties;
        this.metrics = metrics;
    }

    @KafkaListener(
            topics = "${collab.kafka.topic}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void consume(String payload) {
        DocumentOperationEvent event;
        try {
            event = objectMapper.readValue(payload, DocumentOperationEvent.class);
        } catch (Exception exception) {
            log.error("Discarding malformed document event: {}", exception.getMessage());
            return;
        }

        metrics.setKafkaUp(true);
        metrics.kafkaEventConsumed();
        int interval = Math.max(1, properties.snapshot().interval());
        if (event.version() > 0 && event.version() % interval == 0) {
            try {
                snapshotService.createSnapshot(event.documentId(), event.version());
            } catch (RuntimeException exception) {
                log.error("Snapshot for document {} at version {} failed; retrying via Kafka",
                        event.documentId(), event.version(), exception);
                throw exception;
            }
        }
    }
}
