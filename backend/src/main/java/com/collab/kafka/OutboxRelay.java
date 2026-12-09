package com.collab.kafka;

import com.collab.config.CollabProperties;
import com.collab.entity.OutboxEvent;
import com.collab.metrics.CollabMetrics;
import com.collab.repository.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Relays committed outbox rows to Kafka.
 *
 * <p>Rows are claimed with {@code FOR UPDATE SKIP LOCKED}, so several backend
 * instances can relay concurrently. A send is retried with exponential backoff
 * if Kafka is unavailable; the operation itself has already committed and is
 * never lost because the outbox row remains in PostgreSQL.</p>
 */
@Component
@ConditionalOnProperty(prefix = "collab.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final CollabProperties properties;
    private final CollabMetrics metrics;

    public OutboxRelay(OutboxRepository outboxRepository,
                       KafkaTemplate<String, String> kafkaTemplate,
                       CollabProperties properties,
                       CollabMetrics metrics) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${collab.kafka.relay-interval-ms:250}")
    @Transactional
    public void relay() {
        List<OutboxEvent> events = outboxRepository.lockPending(50);
        for (OutboxEvent event : events) {
            try {
                kafkaTemplate.send(
                                properties.kafka().topic(),
                                event.getPartitionKey(),
                                event.getPayload())
                        .get(10, TimeUnit.SECONDS);
                event.setStatus(OutboxEvent.Status.SENT);
                event.setSentAt(Instant.now());
                event.setLastError(null);
                metrics.setKafkaUp(true);
            } catch (Exception exception) {
                metrics.setKafkaUp(false);
                int attempts = event.getAttempts() + 1;
                event.setAttempts(attempts);
                event.setNextAttemptAt(Instant.now().plusSeconds(backoffSeconds(attempts)));
                event.setLastError(truncate(rootMessage(exception), 2_000));
                log.warn("Outbox event {} could not be sent to Kafka (attempt {}): {}",
                        event.getId(), attempts, rootMessage(exception));
            }
            outboxRepository.save(event);
        }
    }

    private long backoffSeconds(int attempts) {
        return Math.min(60L, 1L << Math.min(attempts, 6));
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
