package com.collab.config;

import com.collab.entity.Document;
import com.collab.entity.DocumentPermission;
import com.collab.entity.PermissionRole;
import com.collab.entity.User;
import com.collab.ot.Delta;
import com.collab.ot.Op;
import com.collab.repository.DocumentPermissionRepository;
import com.collab.repository.DocumentRepository;
import com.collab.repository.UserRepository;
import com.collab.service.CheckpointService;
import com.collab.service.DocumentContent;
import com.collab.service.SnapshotService;
import com.collab.util.AvatarColors;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Seeds a demo workspace on an empty database so the UI is useful immediately.
 * The password is intentionally a documented demo credential, never a real
 * secret. Seeding is skipped when any user already exists.
 */
@Component
@ConditionalOnProperty(prefix = "collab", name = "seed-demo", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final UserRepository userRepository;
    private final DocumentRepository documentRepository;
    private final DocumentPermissionRepository permissionRepository;
    private final PasswordEncoder passwordEncoder;
    private final CheckpointService checkpointService;
    private final SnapshotService snapshotService;
    private final ObjectMapper objectMapper;

    @PersistenceContext
    private EntityManager entityManager;

    public DemoDataSeeder(UserRepository userRepository,
                          DocumentRepository documentRepository,
                          DocumentPermissionRepository permissionRepository,
                          PasswordEncoder passwordEncoder,
                          CheckpointService checkpointService,
                          SnapshotService snapshotService,
                          ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.documentRepository = documentRepository;
        this.permissionRepository = permissionRepository;
        this.passwordEncoder = passwordEncoder;
        this.checkpointService = checkpointService;
        this.snapshotService = snapshotService;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // Every backend node may start at once. A transaction-scoped advisory
        // lock serializes the check-then-insert sequence so only one node
        // seeds; the others observe the seeded rows and exit.
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(731927341)")
                .getSingleResult();
        if (userRepository.count() > 0) {
            return;
        }
        User alice = user("alice@example.com", "alice", "Alice Sharma");
        User bob = user("bob@example.com", "bob", "Bob Chen");
        User carol = user("carol@example.com", "carol", "Carol Diaz");

        Document launch = document(
                "Q4 Product Launch Plan",
                alice,
                Delta.of(
                        Op.insert("Q4 Product Launch Plan\n", Map.of("bold", true, "header", 1)),
                        Op.insert("A shared workspace for the launch team.\n\n", Map.of("italic", true)),
                        Op.insert("Goals\n", Map.of("bold", true, "header", 2)),
                        Op.insert("Ship the collaborative editor to the design partner cohort.\n"),
                        Op.insert("Keep p99 edit latency under 150 ms.\n\n"),
                        Op.insert("Owners\n", Map.of("bold", true, "header", 2)),
                        Op.insert("Alice — product\n"),
                        Op.insert("Bob — engineering\n"),
                        Op.insert("Carol — design review\n")));
        share(launch, bob, PermissionRole.EDITOR);
        share(launch, carol, PermissionRole.VIEWER);

        Document notes = document(
                "Engineering Notes",
                bob,
                Delta.of(
                        Op.insert("Engineering Notes\n", Map.of("bold", true, "header", 1)),
                        Op.insert("Architecture decisions and open questions.\n\n"),
                        Op.insert("Consistency\n", Map.of("bold", true, "header", 2)),
                        Op.insert("PostgreSQL row locks serialize edits per document. "
                                + "Redis broadcasts committed operations. Kafka stores the durable stream.\n")));
        share(notes, alice, PermissionRole.EDITOR);

        document(
                "Personal Ideas",
                carol,
                Delta.of(
                        Op.insert("Personal Ideas\n", Map.of("bold", true, "header", 1)),
                        Op.insert("A private scratchpad for Carol.\n")));

        log.info("Seeded demo users alice@example.com, bob@example.com, carol@example.com "
                + "(password: password123)");
    }

    private User user(String email, String username, String displayName) {
        UUID id = UUID.randomUUID();
        User user = new User(
                id,
                email,
                username,
                displayName,
                passwordEncoder.encode("password123"),
                AvatarColors.forId(id));
        return userRepository.save(user);
    }

    private Document document(String title, User owner, Delta content) {
        Delta normalized = DocumentContent.normalize(content);
        Document document = new Document(UUID.randomUUID(), title, write(normalized), owner);
        documentRepository.save(document);
        permissionRepository.save(new DocumentPermission(
                UUID.randomUUID(), document, owner, PermissionRole.OWNER));
        checkpointService.createVersionCheckpoint(document, owner, "Created");
        snapshotService.createInitialSnapshot(document);
        return document;
    }

    private void share(Document document, User user, PermissionRole role) {
        permissionRepository.save(new DocumentPermission(
                UUID.randomUUID(), document, user, role));
    }

    private String write(Delta delta) {
        try {
            return objectMapper.writeValueAsString(delta);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize demo content", exception);
        }
    }
}
