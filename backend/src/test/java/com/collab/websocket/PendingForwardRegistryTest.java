package com.collab.websocket;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class PendingForwardRegistryTest {

    @Test
    void completesBeforeTimeout() {
        PendingForwardRegistry registry = new PendingForwardRegistry();
        UUID operationId = UUID.randomUUID();
        CountDownLatch timedOut = new CountDownLatch(1);

        registry.register(operationId, 5_000, timedOut::countDown);

        assertThat(registry.isPending(operationId)).isTrue();
        assertThat(registry.complete(operationId)).isTrue();
        assertThat(registry.complete(operationId)).isFalse();
        assertThat(timedOut.getCount()).isEqualTo(1);
        registry.shutdown();
    }

    @Test
    void runsFallbackAfterTimeout() {
        PendingForwardRegistry registry = new PendingForwardRegistry();
        UUID operationId = UUID.randomUUID();
        CountDownLatch timedOut = new CountDownLatch(1);

        registry.register(operationId, 50, timedOut::countDown);

        await().atMost(2, TimeUnit.SECONDS).until(() -> timedOut.getCount() == 0);
        assertThat(registry.isPending(operationId)).isFalse();
        assertThat(registry.complete(operationId)).isFalse();
        registry.shutdown();
    }
}
