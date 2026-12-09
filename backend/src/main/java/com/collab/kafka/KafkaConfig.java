package com.collab.kafka;

import com.collab.config.CollabProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    @Bean
    @ConditionalOnProperty(prefix = "collab.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
    public NewTopic documentEventsTopic(CollabProperties properties) {
        return TopicBuilder.name(properties.kafka().topic())
                .partitions(Math.max(1, properties.kafka().partitions()))
                .replicas(1)
                .build();
    }
}
