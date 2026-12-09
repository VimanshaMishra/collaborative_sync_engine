# Architecture

## System context

```mermaid
flowchart TB
    subgraph Clients["Clients"]
        A["Browser A<br/>React + Quill"]
        B["Browser B<br/>React + Quill"]
        C["Browser C<br/>React + Quill"]
    end

    subgraph Edge["Edge"]
        ING["Ingress / Gateway<br/>nginx"]
        FE["Frontend<br/>static assets"]
    end

    subgraph Backends["Spring Boot cluster"]
        B1["backend-0"]
        B2["backend-1"]
        B3["backend-2"]
    end

    subgraph State["Stateful services"]
        PG[("PostgreSQL<br/>authoritative state")]
        RD[("Redis<br/>pub/sub + presence")]
        KF[("Kafka KRaft<br/>durable event stream")]
    end

    subgraph Observability["Observability"]
        PR["Prometheus"]
        GR["Grafana"]
    end

    A --> ING
    B --> ING
    C --> ING
    ING -->|"/"| FE
    ING -->|"/api, /ws"| B1
    ING --> B2
    ING --> B3

    B1 --> PG
    B2 --> PG
    B3 --> PG
    B1 <--> RD
    B2 <--> RD
    B3 <--> RD
    B1 -->|"outbox relay"| KF
    B2 -->|"outbox relay"| KF
    B3 -->|"outbox relay"| KF
    KF -->|"snapshot consumer + replay"| B1
    KF --> B2
    KF --> B3

    PR -->|"scrape /actuator/prometheus"| B1
    PR --> B2
    PR --> B3
    GR --> PR
```

The same backend image runs in every node. No node owns a document
permanently: PostgreSQL serializes writes, Redis distributes realtime messages,
and Kafka stores the durable operation stream. The consistent-hash ring only
chooses a *preferred* processor for a document, which reduces cross-node work.

## Components

| Component | Responsibility |
| --- | --- |
| React frontend | Auth, dashboard, Quill editor, STOMP client, client-side OT rebasing, presence/cursors, sharing, versions, recovery UI |
| Gateway | Load-balances REST and long-lived STOMP connections across backend nodes; does not terminate auth |
| Backend | REST API, STOMP endpoints, authorization, OT, operation persistence, outbox, presence, snapshots, recovery |
| PostgreSQL | Authoritative document rows, permissions, operation log, snapshots, user-facing versions, refresh tokens, transactional outbox |
| Redis | Cross-node pub/sub, presence hashes with TTL, node liveness keys, forwarded-operation routing |
| Kafka | Durable ordered operation stream, snapshot trigger, replay source for recovery |
| Prometheus/Grafana | Metrics collection and the provisioned collaboration dashboard |

## Edit path

### Same-node edit

```mermaid
sequenceDiagram
    autonumber
    participant U as Browser
    participant WS as Backend node A
    participant PG as PostgreSQL
    participant R as Redis
    participant K as Kafka

    U->>WS: STOMP SEND /app/documents/{id}/operation
    WS->>WS: authenticate session, require EDITOR
    WS->>PG: SELECT document FOR UPDATE
    PG-->>WS: current version + content
    WS->>WS: idempotency check by operationId
    WS->>WS: transform against operations since baseVersion
    WS->>PG: update document, insert operation, insert outbox row
    PG-->>WS: commit
    WS-->>U: STOMP ack on /user/queue/ack
    WS-->>U: operation broadcast on /topic/documents/{id}
    WS->>R: PUBLISH collab:doc-events
    Note over WS,K: Kafka is asynchronous and not on the ack path
    WS->>K: outbox relay publishes the committed event
```

The ack is sent only after the database transaction commits. A client never
sees an operation that later rolls back.

### Edit forwarded to another node

```mermaid
sequenceDiagram
    autonumber
    participant U as Browser
    participant A as Node A (origin)
    participant R as Redis
    participant B as Node B (preferred owner)
    participant PG as PostgreSQL

    U->>A: operation
    A->>A: consistent hash selects node B
    A->>R: PUBLISH collab:route:nodeB
    A->>A: register pending forward (4 s timeout)
    R-->>B: RouteRequest
    B->>PG: apply with row lock + idempotency
    PG-->>B: committed result
    B->>R: PUBLISH collab:acks
    R-->>A: DistributedAck
    A-->>U: STOMP ack
    A->>R: PUBLISH collab:doc-events
    Note over A,B: If Redis forwarding fails or times out,<br/>node A applies locally. The row lock and<br/>unique operation id make this safe.
```

### Why PostgreSQL is the serialization point

Two edits for the same document can arrive at different nodes at the same time.
`DocumentRepository.findByIdForUpdate` issues `SELECT ... FOR UPDATE`, so only
one transaction can read/transform/write that document row at a time. The
operation log and document state are updated in the same transaction. This is
the correctness boundary; consistent hashing and Redis are optimizations, not
sources of truth.

## Operational Transformation

The wire format is a Quill Delta array:

```json
[
  { "retain": 4 },
  { "insert": "world", "attributes": { "bold": true } },
  { "delete": 2 }
]
```

`com.collab.ot` is a pure Java implementation with no Spring, JPA, Redis, or
transport dependencies. The server and the browser use the same rules.

### Transform rules

For two concurrent deltas `A` and `B` based on the same document length:

- **Insert vs insert:** if both insert at the same position, the
  lexicographically smaller `clientId` goes first. The other operation is
  shifted by a `retain` of the first insert.
- **Insert vs retain/delete:** the insert is kept and the other operation is
  shifted; a delete only consumes characters that existed in the base document.
- **Delete vs delete:** overlapping deletions consume the same base range once;
  neither transformed operation deletes it twice.
- **Retain vs retain:** non-conflicting formatting attributes are merged.
  Conflicting values on the same key are resolved by the larger `clientId`
  (deterministic last-writer-wins). A `null` attribute means "remove this
  attribute".
- Both transformed results are padded to cover the full post-insert document,
  giving the invariant `a' baseLength == b targetLength` and vice versa.

The server transforms an incoming delta against every accepted operation since
the client's `baseVersion`:

```text
transformed = clientDelta
for each accepted op in (baseVersion, currentVersion]:
    transformed = transform(transformed, accepted, clientId, accepted.clientId)
```

Then `transformed.apply(currentDocument)` produces the new authoritative state.

### Stale versions and resync

- `baseVersion < 1` or `baseVersion > currentVersion` is rejected with
  `RESYNC_REQUIRED`.
- A client more than `MAX_STALE_VERSIONS` behind is rejected rather than
  replaying an unbounded history.
- If the operation log is incomplete, the server rejects with
  `RESYNC_REQUIRED`.
- On the client, a version gap, a failed transform, or an out-of-order remote
  operation triggers a resync: fetch the authoritative document over REST and
  rejoin. The server sends a `resync` frame with the full content in some paths.

### Client protocol

The browser keeps **at most one unacknowledged local operation** in flight.
While it waits:

- Remote operations are transformed against the in-flight delta and applied to
  the editor.
- The in-flight delta is rebased forward at the same time.
- When the ack arrives, the server state catches up; edits made during the round
  trip are diffed against the acknowledged state and sent as the next
  operation.

This avoids per-client server state and keeps the server rule simple: transform
against everything since `baseVersion`.

## Distributed routing

`NodeRegistry` maintains `collab:nodes:<nodeId>` keys in Redis with a 15-second
TTL, refreshed every 5 seconds. A consistent hash ring is built over the live
nodes. `routeTarget(documentId)` selects the preferred node.

- If the selected node is self, apply locally.
- Otherwise publish a `RouteRequest` to `collab:route:<target>`.
- If the target does not respond within 4 seconds, or Redis is unavailable, the
  origin node applies locally.
- Duplicate application is prevented by the unique `operationId` in
  `document_operations`; the duplicate path returns the already accepted
  transformed delta.
- `ROUTING_ENABLED=false` forces local processing. Correctness is unchanged.

The ring is rebuilt when the live-node set changes. A node that disappears
expires out of Redis and stops receiving forwarded work.

## Redis channels

| Channel | Payload | Purpose |
| --- | --- | --- |
| `collab:doc-events` | `DocumentOperationEvent` | Broadcast committed operations to other nodes |
| `collab:presence` | `PresenceMessage` | Broadcast join/leave/current-user lists |
| `collab:cursors` | `CursorBroadcast` | Broadcast selection ranges |
| `collab:route:<nodeId>` | `RouteRequest` | Forward an operation to the preferred owner |
| `collab:acks` | `DistributedAck` | Return the accepted result to the origin node |
| `collab:route-errors` | `RouteError` | Return validation/resync errors to the origin node |

Redis pub/sub is best-effort. If a publish is lost, clients on other nodes miss
that live frame; the version-gap check in the browser requests a resync. The
authoritative state in PostgreSQL and the durable Kafka stream are unaffected.

## Presence

- One Redis hash per document: `collab:presence:<documentId>`.
- Field: session id. Value: serialized `PresenceEntry` with user metadata and
  an expiry timestamp.
- The hash TTL is refreshed on joins, heartbeats, and cursor updates.
- Clients send an application heartbeat every 10 seconds; the default presence
  TTL is 30 seconds.
- A local in-memory mirror keeps presence working for sessions on the same node
  if Redis is temporarily unavailable.
- Users are deduplicated by user id for display; multiple tabs are separate
  sessions but one avatar.
- A scheduled cleanup removes expired entries from the local mirror and Redis.

## Kafka event sourcing

### Outbox

The operation transaction writes an `outbox_events` row in the same commit as
the document and operation rows. `OutboxRelay` claims up to 50 pending rows with
`FOR UPDATE SKIP LOCKED`, so multiple backend nodes can relay concurrently.

- Success: mark `SENT`, clear the error, set `sent_at`.
- Failure: increment attempts, set `next_attempt_at` with exponential backoff
  (1s, 2s, 4s ... capped at 60s), record the root error.
- The row stays in PostgreSQL until Kafka accepts it. A Kafka outage therefore
  delays the stream but never loses an accepted edit.

### Topic

- Topic: `collab.document-events` (configurable).
- Key: document id, so all events for one document land on one partition and
  preserve order.
- Payload: `DocumentOperationEvent` with document id, version, operation id,
  client id, user id, base version, transformed delta, base/result length,
  origin node/session, processing node, timestamp.

### Consumer and snapshots

`DocumentEventConsumer` consumes the topic with the `collab-snapshotter` group.
When `version % SNAPSHOT_INTERVAL == 0`, it creates an idempotent snapshot.
Kafka at-least-once delivery is safe because snapshots are keyed by
`(document_id, version)` and duplicate inserts are avoided.

Kafka is not used to build the live document state on every edit. PostgreSQL is
the low-latency source of truth; Kafka is the durable replay stream and
snapshot trigger.

## Snapshot and recovery

```mermaid
sequenceDiagram
    autonumber
    participant API as Recovery API
    participant PG as PostgreSQL
    participant K as Kafka
    participant OT as OT engine

    API->>PG: load current document
    API->>PG: latest snapshot
    alt snapshot exists and is older than current
        API->>K: replay events after snapshot version
        K-->>API: ordered events
        API->>OT: apply events to snapshot content
        OT-->>API: recovered content
        alt Kafka incomplete or unavailable
            API->>PG: load operations after snapshot version
            PG-->>API: ordered operation log
            API->>OT: apply operations
        end
    else no snapshot or snapshot is current
        API-->>API: use current document content
    end
    API->>API: compare recovered content with stored content
    opt repair requested and content differs
        API->>OT: diff(current, recovered)
        API->>PG: apply diff as a normal OT operation
        API->>PG: write a fresh snapshot
    end
    API-->>API: return RecoveryReport
```

Recovery sources, in order:

1. Latest snapshot in PostgreSQL.
2. Kafka events after the snapshot version (isolated consumer group, no commits,
   10-second timeout, max 100,000 events).
3. If Kafka is disabled/unreachable/incomplete, the PostgreSQL operation log.

Repair is expressed as a normal OT operation. Connected clients receive it live,
a new document version is appended, and history is not rewritten. The
`RecoveryReport` exposes `source`, `snapshotVersion`, `recoveredVersion`,
`eventsReplayed`, `matchesCurrent`, `repaired`, and the resulting version.

## Version history

- A checkpoint is written at document creation.
- Automatic checkpoints every `VERSION_INTERVAL` accepted operations (default
  10), plus manual checkpoints.
- Restore computes a diff from current content to the target version and applies
  it as a normal OT operation, then writes a "Restored vN" checkpoint. Restoring
  is therefore visible to all connected clients and preserves the audit trail.

## Data model

```mermaid
erDiagram
    USERS ||--o{ DOCUMENTS : owns
    USERS ||--o{ DOCUMENT_PERMISSIONS : receives
    USERS ||--o{ DOCUMENT_OPERATIONS : authors
    USERS ||--o{ DOCUMENT_VERSIONS : creates
    USERS ||--o{ REFRESH_TOKENS : has
    DOCUMENTS ||--o{ DOCUMENT_PERMISSIONS : grants
    DOCUMENTS ||--o{ DOCUMENT_INVITES : issues
    DOCUMENTS ||--o{ DOCUMENT_OPERATIONS : records
    DOCUMENTS ||--o{ DOCUMENT_SNAPSHOTS : snapshots
    DOCUMENTS ||--o{ DOCUMENT_VERSIONS : checkpoints

    USERS {
        uuid id PK
        varchar email UK
        varchar username UK
        varchar display_name
        varchar password_hash
        varchar avatar_color
        timestamptz created_at
    }
    DOCUMENTS {
        uuid id PK
        varchar title
        text content
        bigint version
        uuid owner_id FK
        uuid last_edited_by FK
        bigint entity_version
        timestamptz created_at
        timestamptz updated_at
    }
    DOCUMENT_PERMISSIONS {
        uuid id PK
        uuid document_id FK
        uuid user_id FK
        varchar role
        timestamptz last_accessed_at
    }
    DOCUMENT_OPERATIONS {
        uuid id PK
        uuid document_id FK
        bigint version
        bigint base_version
        uuid operation_id UK
        varchar client_id
        uuid user_id FK
        text operation_json
        text transformed_json
        int base_length
        int result_length
        timestamptz created_at
    }
    DOCUMENT_SNAPSHOTS {
        uuid id PK
        uuid document_id FK
        bigint version
        text content
        timestamptz created_at
    }
    DOCUMENT_VERSIONS {
        uuid id PK
        uuid document_id FK
        bigint version
        text content
        varchar label
        uuid created_by FK
        timestamptz created_at
    }
    DOCUMENT_INVITES {
        uuid id PK
        uuid document_id FK
        varchar token UK
        varchar role
        uuid created_by FK
        timestamptz expires_at
    }
    REFRESH_TOKENS {
        uuid id PK
        uuid user_id FK
        varchar token_hash UK
        timestamptz expires_at
        boolean revoked
    }
    OUTBOX_EVENTS {
        uuid id PK
        uuid aggregate_id
        varchar event_type
        varchar partition_key
        text payload
        varchar status
        int attempts
        timestamptz next_attempt_at
        timestamptz sent_at
    }
```

Flyway migration: `backend/src/main/resources/db/migration/V1__init.sql`.
Indexes cover document ownership/update time, permission lookup by user and
document, operation history by `(document_id, version)`, snapshots, versions,
refresh-token hashes, and outbox status/retry time.

## Consistency and failure model

| Failure | Behavior |
| --- | --- |
| Redis down | Local presence mirror and local broadcasts continue; routing falls back to local; cross-node live updates may pause; clients resync on gaps |
| Kafka down | Edits still commit and clients still receive them; outbox rows accumulate and retry; snapshots/replay are delayed; recovery falls back to the PostgreSQL operation log |
| Backend node crashes | Gateway routes new connections to surviving nodes; presence expires; forwarded operations time out and are applied locally by the origin |
| PostgreSQL unavailable | Edits cannot commit; API and STOMP operation processing fail with errors; no silent data loss |
| Client disconnects | Presence expires after TTL; on reconnect the client fetches the document and rejoins |
| Duplicate operation | Unique `operation_id` returns the stored result without applying twice |
| Concurrent edits | PostgreSQL row lock serializes; OT transforms stale operations; no silent lost updates |
| Kafka duplicate delivery | Snapshot creation is idempotent by document/version |

## Scaling model

- Backend nodes are stateless apart from local WebSocket sessions, presence
  mirrors, and a small permission cache. Add replicas behind the gateway.
- STOMP connections are pinned to one backend for their lifetime. A reconnect
  can land on any node; state is reloaded from PostgreSQL.
- The consistent hash ring uses the live node set. Extra nodes outside
  `COLLAB_NODES` can still accept connections and forward operations.
- PostgreSQL is the write bottleneck per document. Different documents can be
  written concurrently up to the connection pool size.
- Kafka partitions are keyed by document id; increase partitions only with a
  planned key/ordering review.
- Redis pub/sub fan-out grows with connected users per document. For very large
  rooms, shard documents or introduce a dedicated fan-out tier.

## Security model

- Access tokens are short-lived JWTs (default 15 minutes), signed with HMAC-SHA.
- Refresh tokens are random 256-bit values stored as SHA-256 hashes, rotated on
  use, and revocable.
- REST endpoints require a bearer token except auth, health, metrics, and API
  docs.
- STOMP handshake requires a JWT as `?token=` or an `Authorization: Bearer`
  header. Subscriptions are limited to the user's own queues and document
  topics the user can view; direct sends to broker topics are rejected.
- Roles: `OWNER` manages sharing/deletion; `EDITOR` edits; `VIEWER` reads and
  receives live updates.
- Invites are random tokens with an expiry; accepting one grants the configured
  role.
- CORS and WebSocket origins are allow-listed by configuration.

See [API.md](API.md) for endpoint and message formats, and
[OPERATIONS.md](OPERATIONS.md) for deployment, monitoring, and failure drills.
