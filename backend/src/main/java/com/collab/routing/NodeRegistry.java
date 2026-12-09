package com.collab.routing;

import com.collab.config.CollabProperties;
import com.collab.metrics.CollabMetrics;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks which backend nodes are alive using short-lived Redis keys and maps a
 * document id onto a preferred node with a consistent hash ring.
 *
 * <p>Redis liveness is advisory. If Redis is unavailable, or if no other node
 * has registered, routing falls back to this node. Correctness never depends on
 * the routing decision: every accepted edit is serialized by a PostgreSQL row
 * lock, so processing an operation on a non-preferred node is still safe.</p>
 */
@Component
public class NodeRegistry {

    private static final Logger log = LoggerFactory.getLogger(NodeRegistry.class);
    private static final String NODE_KEY_PREFIX = "collab:nodes:";
    private static final Duration NODE_TTL = Duration.ofSeconds(15);

    private final StringRedisTemplate redisTemplate;
    private final CollabProperties properties;
    private final CollabMetrics metrics;
    private final String self;
    private final Set<String> configuredNodes;

    private volatile ConsistentHashRing cachedRing;
    private volatile Set<String> cachedNodes = Set.of();

    public NodeRegistry(StringRedisTemplate redisTemplate, CollabProperties properties, CollabMetrics metrics) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.metrics = metrics;
        this.self = properties.nodeId();
        this.configuredNodes = Set.copyOf(properties.nodes());
    }

    @Scheduled(fixedDelay = 5_000L, initialDelay = 0L)
    public void heartbeat() {
        try {
            redisTemplate.opsForValue().set(
                    NODE_KEY_PREFIX + self, Instant.now().toString(), NODE_TTL);
            metrics.setRedisUp(true);
        } catch (RuntimeException exception) {
            metrics.setRedisUp(false);
            log.debug("Node heartbeat could not reach Redis: {}", exception.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        try {
            redisTemplate.delete(NODE_KEY_PREFIX + self);
        } catch (RuntimeException ignored) {
            // Best effort; the key expires on its own.
        }
    }

    public String self() {
        return self;
    }

    public boolean isSelf(String nodeId) {
        return self.equals(nodeId);
    }

    /**
     * Nodes currently considered alive. This node is always included, and the
     * configured node list is used as a fallback only when Redis is reachable
     * but no heartbeats have been observed yet.
     */
    public Set<String> liveNodes() {
        Set<String> live = new HashSet<>();
        live.add(self);
        try {
            Set<String> keys = redisTemplate.keys(NODE_KEY_PREFIX + "*");
            if (keys != null) {
                for (String key : keys) {
                    if (Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
                        live.add(key.substring(NODE_KEY_PREFIX.length()));
                    }
                }
            }
        } catch (RuntimeException exception) {
            log.debug("Could not read live nodes from Redis: {}", exception.getMessage());
        }
        // If Redis is down entirely, keep routing local rather than guessing
        // that configured-but-unreachable peers are alive.
        return Set.copyOf(live);
    }

    public String routeTarget(UUID documentId) {
        if (!properties.routing().enabled()) {
            return self;
        }
        Set<String> nodes = liveNodes();
        if (nodes.size() <= 1) {
            return self;
        }
        ConsistentHashRing ring = ringFor(nodes);
        String target = ring.nodeFor(documentId.toString());
        return nodes.contains(target) ? target : self;
    }

    public ConsistentHashRing ring() {
        return ringFor(liveNodes());
    }

    public Set<String> configuredNodes() {
        return configuredNodes;
    }

    private ConsistentHashRing ringFor(Set<String> nodes) {
        Set<String> snapshot = Set.copyOf(nodes);
        if (!snapshot.equals(cachedNodes) || cachedRing == null) {
            synchronized (this) {
                if (!snapshot.equals(cachedNodes) || cachedRing == null) {
                    cachedRing = new ConsistentHashRing(snapshot);
                    cachedNodes = snapshot;
                    log.info("Consistent hash ring updated for nodes {}", snapshot);
                }
            }
        }
        return cachedRing;
    }
}
