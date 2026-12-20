package com.collab.integration;

import com.collab.dto.auth.AuthResponse;
import com.collab.dto.auth.RegisterRequest;
import com.collab.dto.document.CreateDocumentRequest;
import com.collab.dto.document.DocumentResponse;
import com.collab.dto.document.UpdateDocumentRequest;
import com.collab.dto.operation.OperationCommand;
import com.collab.dto.operation.OperationResult;
import com.collab.dto.share.ShareRequest;
import com.collab.dto.version.VersionSummary;
import com.collab.entity.Document;
import com.collab.entity.PermissionRole;
import com.collab.ot.Delta;
import com.collab.ot.Op;
import com.collab.ot.RichTextDocument;
import com.collab.recovery.RecoveryReport;
import com.collab.recovery.RecoveryService;
import com.collab.repository.DocumentRepository;
import com.collab.service.AuthService;
import com.collab.service.DocumentService;
import com.collab.service.OperationService;
import com.collab.service.SnapshotService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end integration tests against real PostgreSQL, Redis, and Kafka.
 *
 * <p>They are skipped automatically when Docker is not available (for example
 * on a laptop without Docker Desktop), and run in CI. This is intentional: a
 * test that silently substituted H2 would not exercise PostgreSQL row locks,
 * Redis pub/sub, or Kafka partitions.</p>
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "collab.seed-demo=false",
        "collab.routing.enabled=false",
        "collab.kafka.enabled=true",
        "collab.node-id=test-node",
        "collab.nodes=test-node",
        "collab.snapshot.interval=1000",
        "collab.version.interval=1000",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.consumer.auto-offset-reset=earliest"
})
class CollaborationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @Container
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private AuthService authService;

    @Autowired
    private DocumentService documentService;

    @Autowired
    private OperationService operationService;

    @Autowired
    private SnapshotService snapshotService;

    @Autowired
    private RecoveryService recoveryService;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void restAuthSharingEditingAndVersionRestoreFlow() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        AuthResponse alice = register("alice-" + suffix + "@example.com", "alice" + suffix);
        AuthResponse bob = register("bob-" + suffix + "@example.com", "bob" + suffix);

        DocumentResponse created = rest.exchange("/api/documents", HttpMethod.POST,
                authenticated(alice, new CreateDocumentRequest(
                        "Integration doc", Delta.insert("hello\n"))),
                DocumentResponse.class).getBody();
        assertThat(created).isNotNull();
        assertThat(created.role()).isEqualTo(PermissionRole.OWNER);

        rest.exchange("/api/documents/" + created.id() + "/share", HttpMethod.POST,
                authenticated(alice, new ShareRequest(bob.user().email(), PermissionRole.EDITOR, null)),
                String.class);

        DocumentResponse bobView = rest.exchange("/api/documents/" + created.id(), HttpMethod.GET,
                authenticated(bob, null), DocumentResponse.class).getBody();
        assertThat(bobView).isNotNull();
        assertThat(bobView.role()).isEqualTo(PermissionRole.EDITOR);

        DocumentResponse edited = rest.exchange("/api/documents/" + created.id(), HttpMethod.PUT,
                authenticated(bob, new UpdateDocumentRequest(null, Delta.insert("hello world\n"))),
                DocumentResponse.class).getBody();
        assertThat(edited).isNotNull();
        assertThat(edited.version()).isEqualTo(2);
        assertThat(RichTextDocument.fromDelta(edited.content()).toPlainText())
                .isEqualTo("hello world\n");

        List<VersionSummary> versions = rest.exchange(
                "/api/documents/" + created.id() + "/versions", HttpMethod.GET,
                authenticated(alice, null),
                new ParameterizedTypeReference<List<VersionSummary>>() {
                }).getBody();
        assertThat(versions).isNotNull().isNotEmpty();

        VersionSummary original = versions.stream()
                .filter(version -> version.version() == 1)
                .findFirst()
                .orElseThrow();
        DocumentResponse restored = rest.exchange(
                "/api/documents/" + created.id() + "/versions/" + original.id() + "/restore",
                HttpMethod.POST, authenticated(alice, null), DocumentResponse.class).getBody();
        assertThat(restored).isNotNull();
        assertThat(RichTextDocument.fromDelta(restored.content()).toPlainText())
                .isEqualTo("hello\n");
    }

    @Test
    void concurrentOperationsDoNotLoseUpdates() throws Exception {
        AuthResponse owner = register("owner-" + UUID.randomUUID() + "@example.com",
                "owner" + UUID.randomUUID().toString().substring(0, 8));
        DocumentResponse document = documentService.create(owner.user().id(),
                new CreateDocumentRequest("Concurrent", Delta.insert("hello\n")));

        Delta insertA = Delta.of(Op.retain(5), Op.insert("A"));
        Delta insertB = Delta.of(Op.insert("B"));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<OperationResult> first = executor.submit(() -> {
                ready.countDown();
                start.await();
                return operationService.apply(new OperationCommand(
                        document.id(), owner.user().id(), UUID.randomUUID(), "client-a", 1,
                        insertA, null, null));
            });
            Future<OperationResult> second = executor.submit(() -> {
                ready.countDown();
                start.await();
                return operationService.apply(new OperationCommand(
                        document.id(), owner.user().id(), UUID.randomUUID(), "client-b", 1,
                        insertB, null, null));
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            OperationResult resultA = first.get(20, TimeUnit.SECONDS);
            OperationResult resultB = second.get(20, TimeUnit.SECONDS);
            assertThat(List.of(resultA.version(), resultB.version()))
                    .containsExactlyInAnyOrder(2L, 3L);

            Document stored = documentRepository.findById(document.id()).orElseThrow();
            assertThat(stored.getVersion()).isEqualTo(3);
            String text = RichTextDocument.fromDelta(
                    objectMapper.readValue(stored.getContent(), Delta.class)).toPlainText();
            assertThat(text).contains("A").contains("B").contains("hello");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void recoveryRepairsCorruptedDocumentFromSnapshotAndEvents() throws Exception {
        AuthResponse owner = register("recover-" + UUID.randomUUID() + "@example.com",
                "recover" + UUID.randomUUID().toString().substring(0, 8));
        DocumentResponse document = documentService.create(owner.user().id(),
                new CreateDocumentRequest("Recovery", Delta.insert("recover me\n")));

        operationService.apply(new OperationCommand(
                document.id(), owner.user().id(), UUID.randomUUID(), "client-1", 1,
                Delta.of(Op.retain(10), Op.insert("!")), null, null));
        Document afterFirst = documentRepository.findById(document.id()).orElseThrow();
        snapshotService.createSnapshotForCurrent(afterFirst);

        operationService.apply(new OperationCommand(
                document.id(), owner.user().id(), UUID.randomUUID(), "client-1", 2,
                Delta.of(Op.retain(11), Op.insert("?")), null, null));

        RecoveryReport preview = recoveryService.preview(owner.user().id(), document.id());
        assertThat(preview.matchesCurrent()).isTrue();
        assertThat(preview.source()).isIn("KAFKA", "DATABASE");

        Document corrupted = documentRepository.findById(document.id()).orElseThrow();
        corrupted.setContent(objectMapper.writeValueAsString(Delta.insert("corrupted\n")));
        documentRepository.save(corrupted);

        RecoveryReport repair = recoveryService.repair(owner.user().id(), document.id());
        assertThat(repair.repaired()).isTrue();

        Document repaired = documentRepository.findById(document.id()).orElseThrow();
        String text = RichTextDocument.fromDelta(
                objectMapper.readValue(repaired.getContent(), Delta.class)).toPlainText();
        assertThat(text).isEqualTo("recover me!?\n");
    }

    @Test
    void recoveryChecksIndependentSnapshotAtSameVersion() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        AuthResponse owner = register("snapshot" + suffix + "@example.com", "snapshot" + suffix);
        var userId = owner.user().id();
        var id = documentService.create(userId,
                new CreateDocumentRequest("Snapshot", Delta.insert("original\n"))).id();
        Document stored = documentRepository.findById(id).orElseThrow();
        stored.setContent(objectMapper.writeValueAsString(Delta.insert("damaged\n")));
        documentRepository.save(stored);

        RecoveryReport preview = recoveryService.preview(userId, id);
        assertThat(preview.source()).isEqualTo("SNAPSHOT");
        assertThat(preview.matchesCurrent()).isFalse();
        assertThat(recoveryService.repair(userId, id).repaired()).isTrue();
        assertThat(documentService.get(userId, id).content().ops().getFirst().text()).isEqualTo("original\n");
        assertThat(recoveryService.preview(userId, id).matchesCurrent()).isTrue();
    }

    private AuthResponse register(String email, String username) {
        return rest.postForObject("/api/auth/register",
                new RegisterRequest(email, username, username, "password123"),
                AuthResponse.class);
    }

    private HttpEntity<?> authenticated(AuthResponse auth, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(auth.accessToken());
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }
}
