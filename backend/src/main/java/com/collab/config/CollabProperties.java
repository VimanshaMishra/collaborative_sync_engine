package com.collab.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Typed configuration for the collaborative engine. All values can be
 * overridden with environment variables; see application.yml.
 */
@ConfigurationProperties(prefix = "collab")
public record CollabProperties(
        String nodeId,
        List<String> nodes,
        Jwt jwt,
        Snapshot snapshot,
        Version version,
        Presence presence,
        Kafka kafka,
        Routing routing,
        Cors cors,
        boolean seedDemo,
        int maxStaleVersions,
        String frontendUrl) {

    public record Jwt(String secret, Duration accessTtl, Duration refreshTtl) {
    }

    public record Snapshot(int interval, int keep) {
    }

    public record Version(int interval) {
    }

    public record Presence(Duration ttl, Duration cleanupInterval) {
    }

    public record Kafka(String topic, boolean enabled, int partitions) {
    }

    public record Routing(boolean enabled) {
    }

    public record Cors(List<String> allowedOrigins) {
    }
}
