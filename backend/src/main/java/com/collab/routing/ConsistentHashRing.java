package com.collab.routing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Consistent hash ring used to route a document to a preferred backend node.
 *
 * <p>Each physical node is represented by {@code virtualNodes} points on a
 * 64-bit ring. A document id is hashed to the first point clockwise. Adding or
 * removing a node only remaps the keys owned by the adjacent arc, which is the
 * property that makes this useful for horizontal scaling.</p>
 *
 * <p>The ring is an optimization, not a correctness requirement: PostgreSQL row
 * locks still serialize edits if the preferred node is unavailable and another
 * node processes the operation.</p>
 */
public final class ConsistentHashRing {

    private final TreeMap<Long, String> ring = new TreeMap<>();
    private final Set<String> nodes;

    public ConsistentHashRing(Collection<String> nodes) {
        this(nodes, 160);
    }

    public ConsistentHashRing(Collection<String> nodes, int virtualNodes) {
        if (nodes == null || nodes.isEmpty()) {
            throw new IllegalArgumentException("At least one node is required");
        }
        if (virtualNodes < 1) {
            throw new IllegalArgumentException("virtualNodes must be positive");
        }
        this.nodes = Set.copyOf(nodes);
        for (String node : this.nodes) {
            for (int i = 0; i < virtualNodes; i++) {
                ring.put(hash64(node + "#" + i), node);
            }
        }
    }

    public String nodeFor(String key) {
        if (ring.isEmpty()) {
            throw new IllegalStateException("Hash ring is empty");
        }
        Map.Entry<Long, String> entry = ring.ceilingEntry(hash64(key));
        return entry == null ? ring.firstEntry().getValue() : entry.getValue();
    }

    public Set<String> nodes() {
        return Collections.unmodifiableSet(nodes);
    }

    public int size() {
        return ring.size();
    }

    public static long hash64(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            long hash = 0;
            for (int i = 0; i < 8; i++) {
                hash = (hash << 8) | (digest[i] & 0xffL);
            }
            return hash;
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
