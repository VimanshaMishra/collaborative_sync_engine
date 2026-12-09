package com.collab.kafka;

import com.collab.config.CollabProperties;
import com.collab.dto.operation.DocumentOperationEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Replays the durable Kafka event stream for a single document using an
 * isolated consumer group and no commits. The replay is bounded by a timeout
 * and a maximum event count so a huge topic cannot stall an API request. If the
 * stream cannot be read completely, the caller falls back to the operation log
 * in PostgreSQL.
 */
@Service
public class KafkaEventReplayService {

    private static final Logger log = LoggerFactory.getLogger(KafkaEventReplayService.class);
    private static final Duration REPLAY_TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_EVENTS = 100_000;

    private final KafkaProperties kafkaProperties;
    private final CollabProperties collabProperties;
    private final ObjectMapper objectMapper;

    public KafkaEventReplayService(KafkaProperties kafkaProperties,
                                   CollabProperties collabProperties,
                                   ObjectMapper objectMapper) {
        this.kafkaProperties = kafkaProperties;
        this.collabProperties = collabProperties;
        this.objectMapper = objectMapper;
    }

    public List<DocumentOperationEvent> replay(UUID documentId, long afterVersion) {
        if (!collabProperties.kafka().enabled()) {
            return List.of();
        }
        List<String> bootstrapServers = kafkaProperties.getBootstrapServers();
        if (bootstrapServers == null || bootstrapServers.isEmpty()) {
            return List.of();
        }

        Properties properties = consumerProperties(bootstrapServers);
        TreeMap<Long, DocumentOperationEvent> events = new TreeMap<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            List<PartitionInfo> partitions = consumer.partitionsFor(collabProperties.kafka().topic());
            if (partitions == null || partitions.isEmpty()) {
                return List.of();
            }
            List<TopicPartition> topicPartitions = partitions.stream()
                    .map(partition -> new TopicPartition(partition.topic(), partition.partition()))
                    .toList();
            consumer.assign(topicPartitions);
            consumer.seekToBeginning(topicPartitions);
            Map<TopicPartition, Long> endOffsets = consumer.endOffsets(topicPartitions);

            Instant deadline = Instant.now().plus(REPLAY_TIMEOUT);
            boolean complete = false;
            while (!complete && Instant.now().isBefore(deadline)) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(250));
                for (ConsumerRecord<String, String> record : records) {
                    DocumentOperationEvent event = parse(record.value());
                    if (event == null
                            || !documentId.equals(event.documentId())
                            || event.version() <= afterVersion) {
                        continue;
                    }
                    events.putIfAbsent(event.version(), event);
                    if (events.size() > MAX_EVENTS) {
                        throw new IllegalStateException(
                                "Kafka replay exceeded " + MAX_EVENTS + " events for " + documentId);
                    }
                }
                complete = topicPartitions.stream()
                        .allMatch(partition -> consumer.position(partition) >= endOffsets.get(partition));
            }
            if (!complete) {
                throw new IllegalStateException("Kafka replay timed out for document " + documentId);
            }
            return new ArrayList<>(events.values());
        } catch (RuntimeException exception) {
            log.warn("Kafka replay for document {} failed: {}", documentId, exception.getMessage());
            throw exception;
        }
    }

    private Properties consumerProperties(List<String> bootstrapServers) {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", bootstrapServers));
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "collab-replay-" + UUID.randomUUID());
        properties.put(ConsumerConfig.CLIENT_ID_CONFIG, "collab-replay-" + UUID.randomUUID());
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        properties.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 500);
        properties.put(ConsumerConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 5_000);
        properties.put(ConsumerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        return properties;
    }

    private DocumentOperationEvent parse(String payload) {
        try {
            return objectMapper.readValue(payload, DocumentOperationEvent.class);
        } catch (Exception exception) {
            log.warn("Skipping malformed Kafka event during replay: {}", exception.getMessage());
            return null;
        }
    }
}
