package com.collab.routing;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsistentHashRingTest {

    @Test
    void routesTheSameKeyToTheSameNode() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("node-1", "node-2", "node-3"));
        String first = ring.nodeFor("document-42");
        for (int i = 0; i < 100; i++) {
            assertThat(ring.nodeFor("document-42")).isEqualTo(first);
        }
    }

    @Test
    void distributesKeysAcrossAllNodes() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("node-1", "node-2", "node-3"));
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < 3_000; i++) {
            counts.merge(ring.nodeFor("doc-" + i), 1, Integer::sum);
        }
        assertThat(counts.keySet()).containsExactlyInAnyOrder("node-1", "node-2", "node-3");
        // With 160 virtual nodes per physical node, a 10% floor is a very
        // conservative distribution check (ideal is ~33% each).
        counts.values().forEach(count -> assertThat(count).isGreaterThan(300));
    }

    @Test
    void removingANodeOnlyRemapsKeysOwnedByThatNode() {
        ConsistentHashRing three = new ConsistentHashRing(List.of("node-1", "node-2", "node-3"));
        ConsistentHashRing two = new ConsistentHashRing(List.of("node-1", "node-2"));

        Map<String, String> before = new HashMap<>();
        for (int i = 0; i < 1_000; i++) {
            before.put("doc-" + i, three.nodeFor("doc-" + i));
        }
        Set<String> movedFromSurvivors = new HashSet<>();
        for (Map.Entry<String, String> entry : before.entrySet()) {
            String after = two.nodeFor(entry.getKey());
            if (!after.equals(entry.getValue()) && !entry.getValue().equals("node-3")) {
                movedFromSurvivors.add(entry.getKey());
            }
        }
        assertThat(movedFromSurvivors).isEmpty();
    }

    @Test
    void rejectsEmptyNodeSet() {
        assertThatThrownBy(() -> new ConsistentHashRing(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
