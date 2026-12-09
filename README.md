# Collab Sync Engine

A distributed, real-time collaborative rich-text editor. Multiple users edit the
same document concurrently through WebSocket/STOMP, with server-authoritative
operational transformation (OT), presence and cursors, sharing and roles,
version history, snapshot recovery, and a durable Kafka event stream.

The project runs as a multi-node Spring Boot cluster behind nginx, with a React +
Quill frontend, PostgreSQL, Redis, Kafka (KRaft), Prometheus, and Grafana. Docker
Compose and Kubernetes deployments are included.

> **Verification status:** the full Docker Compose stack was executed locally on
> 2026-11-30 through Colima: all 10 services came up and every service with a
> healthcheck reported healthy, and login, document APIs, STOMP editing,
> cross-instance presence/cursors, OT convergence, idempotency, version
> history/restore, recovery, and Prometheus/Grafana were exercised against the
> running stack. Backend unit/OT tests (45), frontend tests, and the production
> frontend build pass. Kubernetes manifests and k6 load tests have **not** been
> executed because `kubectl` and `k6` are not installed; no benchmark numbers are
> claimed. See [Verification](#verification).

## Highlights

- **Real OT engine** — pure Java Delta-based transform with insert/delete/retain
  and rich-text attributes; deterministic concurrent-insert ordering and
  formatting conflict resolution. The same rules are implemented in TypeScript
  on the client.
- **Server-authoritative editing** — every operation is serialized with a
  PostgreSQL `SELECT ... FOR UPDATE` row lock, transformed against the
  operations since the client's base version, and committed atomically with the
  document state, operation log, version checkpoint, and outbox event.
- **Multi-instance correctness** — consistent hashing chooses a preferred
  processing node; Redis forwards operations across nodes; if forwarding fails,
  the origin node applies locally. Correctness never depends on routing.
- **Durable event stream** — a transactional outbox relays committed operations
  to Kafka, keyed by document id. Kafka drives periodic snapshots and is a replay
  source for recovery, with the PostgreSQL operation log as fallback.
- **Snapshot and version recovery** — Kafka-driven snapshots every 50 versions, history
  checkpoints every 10 versions, manual checkpoints, restore-as-an-edit, and a
  preview/repair recovery API that compares stored state with snapshot + replay.
- **Presence and cursors** — Redis-backed presence with TTL/heartbeats, local
  mirror fallback, per-document fan-out, and remote selection overlays.
- **Full application surface** — JWT access/refresh auth, document CRUD,
  ownership, collaborators, invite links, roles (`OWNER`/`EDITOR`/`VIEWER`),
  recent/shared/owned dashboard, search, templates, dark mode, and responsive UI.
- **Operations** — health/readiness probes, Prometheus metrics, a provisioned
  Grafana dashboard, Docker Compose with three backend nodes, Kubernetes
  StatefulSet/HPA/PDB manifests, GitHub Actions, and a k6 load-test scenario.

## Architecture

```mermaid
flowchart LR
    subgraph Clients
        A["Browser A<br/>React + Quill"]
        B["Browser B<br/>React + Quill"]
    end

    subgraph Edge
        FE["Frontend<br/>static assets"]
        GW["Gateway<br/>nginx"]
    end

    subgraph Cluster["Spring Boot cluster"]
        N1["backend-1"]
        N2["backend-2"]
        N3["backend-3"]
    end

    subgraph State
        PG[("PostgreSQL<br/>authoritative")]
        RD[("Redis<br/>pub/sub + presence")]
        KF[("Kafka<br/>durable events")]
    end

    A --> FE
    B --> FE
    FE -->|"/api, /ws"| GW
    GW --> N1
    GW --> N2
    GW --> N3
    N1 <--> PG
    N2 <--> PG
    N3 <--> PG
    N1 <--> RD
    N2 <--> RD
    N3 <--> RD
    N1 -->|outbox| KF
    N2 -->|outbox| KF
    N3 -->|outbox| KF
    KF -->|snapshots/replay| N1
    KF --> N2
    KF --> N3
```

The short version of an edit:

1. The browser sends a Quill Delta over STOMP with a `baseVersion`, stable
   `clientId`, and unique `operationId`.
2. The receiving node authorizes the user and routes the operation to the
   document's preferred hash-ring node, or applies it locally on timeout.
3. The processing node locks the document row, checks idempotency, transforms
   the delta against every accepted operation since `baseVersion`, applies it,
   and commits the new state, operation row, checkpoint if due, and outbox row.
4. The ack and topic broadcast are sent only after commit. Redis carries the
   broadcast to other nodes; Kafka receives the event asynchronously via the
   outbox relay.
5. Clients apply remote operations through the same OT rules and resync if they
   detect a version gap.

Full diagrams and rationale: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Tech stack

| Layer | Technology |
| --- | --- |
| Frontend | React 18, TypeScript, Vite 6, Tailwind CSS 3, Quill 2, `@stomp/stompjs` |
| Backend | Java 21, Spring Boot 3.4, Spring Web, Spring Security, Spring Data JPA, Spring WebSocket/STOMP, Bean Validation, Flyway, springdoc OpenAPI |
| Data | PostgreSQL 16, Redis 7, Kafka 3.8 (KRaft) |
| Observability | Micrometer, Prometheus, Grafana |
| Packaging | Docker, Docker Compose, Kubernetes/Kustomize |
| Testing | JUnit 5, Testcontainers, Vitest, k6 |

## Repository layout

```text
backend/                 Spring Boot service, OT engine, tests, Dockerfile
frontend/                React + TypeScript app, client OT, Vitest, nginx/Dockerfile
gateway/                 nginx configuration for Compose
monitoring/              Prometheus config and Grafana provisioning/dashboard
k8s/                     Kustomize deployment for the full stack
loadtest/                k6 REST + STOMP load scenario and documentation
docs/                    Architecture, API/WebSocket reference, operations runbook
scripts/                 Maintenance helpers (K8s monitoring sync)
docker-compose.yml       Three backend nodes + all dependencies
docker-compose.local.yml Prebuilt-image override for slow networks
render.yaml              Render Blueprint (single-node public demo)
.github/workflows/       CI and manual load-test workflows
src/, build.sh, run.sh   Preserved original plain-Java sample (see below)
```

## Quick start with Docker Compose

Requirements: Docker with Compose v2, and enough memory for PostgreSQL, Redis,
Kafka, three backends, Prometheus, and Grafana (roughly 4–6 GB free is a safe
starting point).

```bash
docker compose up -d --build
docker compose ps
```

The first build compiles the backend and frontend and may take several minutes.
Kafka can take 30–60 seconds to become healthy; the gateway waits for all three
backends.

### macOS without Docker Desktop (Colima)

A headless Docker runtime is enough; Docker Desktop is not required:

```bash
brew install colima docker docker-compose
colima start --cpu 4 --memory 5 --disk 40 --vm-type vz

# Homebrew installs the Compose plugin outside Docker's default plugin path.
mkdir -p ~/.docker
printf '{\n  "cliPluginsExtraDirs": ["/opt/homebrew/lib/docker/cli-plugins"]\n}\n' \
  > ~/.docker/config.json
```

If Maven Central or npm is slow or unreachable from inside the Docker build (the
standard multi-stage build downloads dependencies inside the container), build
the artifacts on the host and use the prebuilt-image override:

```bash
(cd backend && ./mvnw -q -DskipTests package)
(cd frontend && npm ci && npm run build)
docker compose -f docker-compose.yml -f docker-compose.local.yml up -d --build
```

`docker-compose.local.yml` only swaps the backend/frontend Dockerfiles for
`Dockerfile.prebuilt`, which packages the already-built JAR and `dist/`. The
standard `Dockerfile`s remain the CI and production path. Give Colima at least
5 GB of memory; the full stack uses roughly 3 GB at idle.

| URL | What |
| --- | --- |
| <http://localhost:3000> | Frontend |
| <http://localhost:8080> | Gateway (REST `/api`, WebSocket `/ws`, `/healthz`) |
| <http://localhost:8081–8083> | Individual backend nodes |
| <http://localhost:9090> | Prometheus |
| <http://localhost:3001> | Grafana (`admin` / `admin`) |

Demo accounts (created only when the database has no users):

| Email | Password | Role in seeded documents |
| --- | --- | --- |
| `alice@example.com` | `password123` | Owner |
| `bob@example.com` | `password123` | Editor |
| `carol@example.com` | `password123` | Viewer |

Open two browser profiles (or a normal and a private window), sign in as Alice
and Bob, open the same document, and edit. Presence avatars and remote cursors
appear in the editor.

Useful commands:

```bash
docker compose logs -f backend-1 backend-2 backend-3
docker compose stop redis          # failure drill: local fallback
docker compose start redis
docker compose down                # keep volumes
docker compose down -v             # delete all local data
```

## Local development

The backend needs PostgreSQL, Redis, and Kafka. The quickest way to provide just
the dependencies is:

```bash
docker compose up -d postgres redis kafka
```

Run the backend with the Maven wrapper (no global Maven required):

```bash
cd backend
./mvnw spring-boot:run
```

Defaults point at `localhost:5432`, `localhost:6379`, and `localhost:9092`;
Flyway creates the schema, and the demo seeder runs on an empty database. The
backend listens on `http://localhost:8080`.

Run the frontend in another terminal:

```bash
cd frontend
npm install
npm run dev
```

Vite serves <http://localhost:5173> and proxies `/api` and `/ws` to
`http://localhost:8080`. Override the proxy target with `VITE_BACKEND_URL`.

If you run the backend without Kafka, set `KAFKA_ENABLED=false`. Edits and acks
still work; periodic Kafka-driven snapshots, the snapshot consumer, and Kafka
replay are disabled, and recovery falls back to the PostgreSQL operation log.

## Testing

```bash
# Backend: OT, hash ring, replay, content normalization, forwarding timeout,
# roles, and Docker-gated integration/concurrency/recovery tests
cd backend
./mvnw test

# Frontend: OT transform/apply/diff unit tests
cd frontend
npm test

# Production TypeScript + Vite build
npm run build
```

`./mvnw verify` is what CI runs. The Testcontainers suite
(`CollaborationIntegrationTest`) starts PostgreSQL, Redis, and Kafka containers
and is skipped automatically when Docker is unavailable.

On macOS with Colima, point Testcontainers at the Colima socket and pass the
daemon's API version as system properties (docker-java otherwise defaults to
API 1.32, which current Docker releases reject):

```bash
cd backend
TESTCONTAINERS_RYUK_DISABLED=true ./mvnw \
  -Dtest=CollaborationIntegrationTest \
  -Ddocker.host=unix://$HOME/.colima/default/docker.sock \
  -Dapi.version="$(docker version --format '{{.Server.APIVersion}}')" \
  test
```

### Verification

Last local verification on 2026-11-30 (macOS 26.5.2 arm64, Colima 0.10.3,
Docker 29.10.1, Compose 5.8.1):

| Check | Result |
| --- | --- |
| `backend/./mvnw test` | 45 run, 0 failures, 0 errors, 3 skipped (Docker-gated suite) |
| Docker-gated `CollaborationIntegrationTest` | 3 run, 0 failures, 0 errors, 0 skipped |
| `frontend/npm test` | 8 passed |
| `frontend/npm run build` | success (TypeScript + Vite) |
| YAML validation (Compose, K8s, monitoring, workflows, `application.yml`) | pass |
| Grafana dashboard JSON | pass |
| Docker Compose stack (Colima, prebuilt-image override) | 10/10 services up; all 8 services with healthchecks healthy |
| REST smoke tests | login, `/auth/me`, document list/search, versions, collaborators, system info, recovery, restore, delete |
| STOMP smoke tests | join/init, presence, cursor, ack/broadcast, persistence, cross-instance fan-out, idempotent retry, concurrent OT convergence |
| Prometheus / Grafana | all 3 backends scraped; `collab_*` metrics, outbox depth, and Kafka consumer lag queried; dashboard provisioned |
| Redis outage drill | edit acknowledged and persisted with Redis stopped; local presence fell back; `collab_redis_up` returned to 1 after restart |
| Kafka outage drill | edit committed with Kafka stopped; outbox backed up; recovery fell back to `DATABASE`; after restart the outbox drained and recovery used `KAFKA` |
| `kubectl`/Kustomize, k6 | not run here (`kubectl` and `k6` not installed) |

The 3 Docker-gated tests are the end-to-end REST, concurrent-edit, and recovery
tests in `backend/src/test/java/com/collab/integration/CollaborationIntegrationTest.java`.
They run in CI and passed locally using the Colima command above. The plain
`./mvnw test` invocation skips them when Testcontainers cannot auto-detect
Docker.

## Load testing

[`loadtest/collab-load-test.js`](loadtest/collab-load-test.js) registers unique
users, creates and shares documents, drives REST reads, opens real STOMP
connections, joins documents, sends Quill Delta inserts, heartbeats, and cursor
updates, and measures ack latency, error rate, broadcasts, and own-echo delivery.

```bash
k6 run -e BASE_URL=http://localhost:8080 -e USERS=100 -e DURATION=2m \
  --summary-export=loadtest/results/100-users-summary.json \
  loadtest/collab-load-test.js

k6 run -e BASE_URL=http://localhost:8080 -e USERS=250 -e RAMP=45s -e DURATION=3m \
  --summary-export=loadtest/results/250-users-summary.json \
  loadtest/collab-load-test.js

k6 run -e BASE_URL=http://localhost:8080 -e USERS=500 -e DOCUMENTS=5 \
  -e RAMP=60s -e DURATION=3m \
  --summary-export=loadtest/results/500-users-summary.json \
  loadtest/collab-load-test.js
```

No results are committed. `loadtest/results/` is ignored except for its README.
See [loadtest/README.md](loadtest/README.md) for metrics, thresholds, cleanup,
and the result-recording format. Do not present a threshold as a benchmark: it
is a pass/fail goal for the environment you test.

## Deployment

### Docker Compose

`docker compose up -d --build` runs the complete stack described above. Compose
uses fixed node ids `backend-1`, `backend-2`, and `backend-3`; the gateway
upstream lists the same names.

### Kubernetes

The `k8s/` bundle is self-contained Kustomize:

```bash
# Replace the placeholder images and secrets first
kubectl apply -k k8s
kubectl -n collab rollout status statefulset/backend --timeout=5m
```

The backend is a 3-replica StatefulSet (`backend-0..2`) with an HPA (3–6), PDB,
anti-affinity, probes, and a read-only root filesystem. Kafka, PostgreSQL, and
Redis are single-replica development deployments; use managed or operator-based
services for production. See [k8s/README.md](k8s/README.md).

`kubectl apply -f k8s` will not work because Grafana/Prometheus/nginx ConfigMaps
are generated by Kustomize.

### Render (single-node demo)

[`render.yaml`](render.yaml) deploys a public single-node version on
[Render](https://render.com): the React app as a static site, the Spring Boot API
as a Docker web service, and managed PostgreSQL and Key Value (Redis). Kafka,
the nginx gateway, and Prometheus/Grafana are omitted; edits, presence, history,
and PostgreSQL-backed recovery still work.

1. Push the repository to GitHub.
2. In Render, choose **New > Blueprint** and select the repository.
3. Apply the Blueprint and wait for the first build.

The default plans are free: the API sleeps when idle and free PostgreSQL expires
after 30 days. Upgrade the database before then to keep data. Full setup,
configuration, limits, and troubleshooting: [docs/DEPLOY_RENDER.md](docs/DEPLOY_RENDER.md).

### CI

- [`.github/workflows/ci.yml`](.github/workflows/ci.yml): backend tests
  (including Testcontainers), frontend tests/build, Compose and Kustomize
  validation with kubeconform, and GHCR image builds.
- [`.github/workflows/load-test.yml`](.github/workflows/load-test.yml): manual
  k6 run against an environment you provide; it does not start a stack and does
  not fabricate results.

## Configuration

Every backend setting is environment-driven; see the full table in
[docs/OPERATIONS.md](docs/OPERATIONS.md#configuration-reference). The most
important values:

| Variable | Default | Purpose |
| --- | --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local Compose values | PostgreSQL |
| `REDIS_HOST`, `REDIS_PORT` | `localhost:6379` | Pub/sub and presence |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Durable event stream |
| `KAFKA_ENABLED` | `true` | Disable Kafka relay/consumer/replay |
| `NODE_ID` | `node-1` | Unique node id |
| `COLLAB_NODES` | `node-1,node-2,node-3` | Consistent-hash ring members |
| `JWT_SECRET` | development value | At least 32 bytes; change in every real environment |
| `JWT_ACCESS_TTL` / `JWT_REFRESH_TTL` | `PT15M` / `P7D` | Token lifetimes |
| `SEED_DEMO` | `true` | Seed demo data on an empty database |
| `SNAPSHOT_INTERVAL` / `SNAPSHOT_KEEP` | `50` / `5` | Snapshot cadence and retention |
| `VERSION_INTERVAL` | `10` | Automatic history checkpoint cadence |
| `PRESENCE_TTL` | `PT30S` | Presence expiry |
| `ROUTING_ENABLED` | `true` | Cross-node forwarding |
| `CORS_ALLOWED_ORIGINS` | localhost origins | REST and STOMP origin allow-list |

## API and WebSocket

- Swagger UI on a backend node: <http://localhost:8081/swagger-ui.html>
- OpenAPI JSON on a backend node: <http://localhost:8081/v3/api-docs>
- Full REST and STOMP reference: [docs/API.md](docs/API.md)

The gateway routes `/api` and `/ws`; it does not proxy `/swagger-ui`,
`/v3/api-docs`, or `/actuator`. Use an individual backend port in Compose, or
port-forward a backend pod in Kubernetes.

STOMP endpoint: `ws://localhost:8080/ws?token=<accessToken>` (native clients may
send `Authorization: Bearer ...` on the handshake). Subscribe to
`/topic/documents/{id}` and `/user/queue/{init,ack,errors,resync}`; send edits to
`/app/documents/{id}/operation`.

## Design decisions

- **Quill Delta is the canonical format.** Content is stored as an insert-only
  Delta; edits are insert/retain/delete arrays with optional attributes.
- **PostgreSQL is the correctness boundary.** The row lock serializes edits per
  document across nodes. Consistent hashing and Redis reduce cross-node work but
  are never required for correctness.
- **OT tie-break is deterministic.** Concurrent inserts at the same position are
  ordered by lexicographically smaller `clientId` first. Concurrent formatting
  of the same range is merged; conflicting values are resolved
  last-writer-wins by server order.
- **Clients keep one operation in flight.** Remote operations are transformed
  against the in-flight delta and the local delta is rebased until the ack
  arrives, avoiding per-client server state.
- **Kafka is asynchronous.** The operation ack depends on the PostgreSQL commit,
  not Kafka. The outbox survives broker outages and retries with backoff.
- **Redis is best-effort.** If pub/sub is lost, clients detect a version gap and
  resync. Presence has a local mirror and TTL cleanup.
- **Restore and repair are edits.** They append a normal OT operation and a
  checkpoint, so connected clients converge live and history is not rewritten.
- **JWTs are short-lived and refresh tokens rotate.** Refresh tokens are opaque,
  hashed at rest, single-use, and revocable.

## Known limitations

- PostgreSQL and Kafka manifests are single-replica development deployments.
  Production needs replication, backups, and anti-affinity (or managed
  services).
- Rich-text **text** convergence is guaranteed by OT; conflicting formatting of
  the exact same range resolves last-writer-wins. There is no intent-preserving
  formatting merge beyond that rule.
- There is no offline editing mode. A disconnected client reloads authoritative
  state and rejoins on reconnect.
- Redis pub/sub is fire-and-forget. A lost live frame is repaired by resync, not
  replayed from Redis.
- Rate limiting, WAF, and abuse controls are expected at the ingress/gateway;
  the application does not implement them.
- Kafka replay scans the topic for a document and is bounded (10-second read
  timeout, 100,000 events per recovery attempt). Very large histories should
  rely on snapshots and the PostgreSQL operation log.
- The K8s images are placeholders (`ghcr.io/your-org/...`) and must be replaced.
- The HPA can add backend pods outside `COLLAB_NODES`; they serve traffic but are
  not ring owners until the ConfigMap is updated.
- Load-test results are not included; run the scenario against your own
  environment.

## Documentation

| Document | Contents |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Context, edit/forwarding/recovery sequences, OT rules, Redis channels, Kafka/outbox, data model, failure model, scaling, security |
| [docs/API.md](docs/API.md) | REST endpoints, errors, Delta format, auth, documents, sharing, versions, recovery, STOMP frames and permissions |
| [docs/OPERATIONS.md](docs/OPERATIONS.md) | Configuration, health, monitoring/alerting, scaling, failure drills, backup/restore, upgrades, troubleshooting |
| [loadtest/README.md](loadtest/README.md) | k6 scenario, 100/250/500-user commands, metrics, thresholds, result recording |
| [k8s/README.md](k8s/README.md) | Kubernetes prerequisites, deploy, monitoring, scaling, hardening |
| [docs/DEPLOY_RENDER.md](docs/DEPLOY_RENDER.md) | Render Blueprint deployment, free-tier limits, configuration, troubleshooting |

## Preserved legacy sample

The repository root still contains the original plain-Java sample that predates
the collaboration engine:

```text
src/main/java/com/aman/Main.java
build.sh
run.sh
```

It is independent of the Spring Boot application and is kept so the original
entry point continues to work:

```bash
./build.sh
./run.sh
```

Compiled classes go to `build/classes` and are ignored by git. The collaboration
engine lives in `backend/` and `frontend/` and is started with Docker Compose or
the Maven/Vite development commands above.
