# Load testing

`collab-load-test.js` is a [k6](https://k6.io/) scenario that exercises the real
REST and STOMP paths:

1. `setup()` registers unique users, creates one or more documents, and shares
   each document with its assigned users.
2. A small REST scenario repeatedly lists documents and fetches a document.
3. Each realtime VU opens a WebSocket, authenticates with its JWT, negotiates
   STOMP, subscribes to its user queues and the document topic, joins the
   document, then sends real Quill Delta inserts. It also sends presence
   heartbeats and cursor updates.
4. `teardown()` deletes the test documents.

No results are stored in this repository. Run the script against a real
environment and record only the numbers you observe, together with the
environment details described below.

## Prerequisites

- A running stack (Docker Compose, Kubernetes, or another deployment)
- k6 installed (`brew install k6`, the k6 apt repository, or a container)
- Enough file descriptors and ephemeral ports on the load-generator host

For 500 users, run k6 on a machine separate from the backend. The default
single-document scenario fans every operation out to every connected user, so
the load generator, network, and browser-equivalent message handling are part
of the measurement.

## Quick start with Docker Compose

```bash
# From the repository root
docker compose up -d --build

# Wait until the gateway is healthy
curl -fsS http://localhost:8080/healthz || true
# The gateway proxies /api and /ws; use the frontend at http://localhost:3000
# for a manual smoke test.

mkdir -p loadtest/results
k6 run \
  -e BASE_URL=http://localhost:8080 \
  -e USERS=100 \
  -e DURATION=2m \
  -e RAMP=30s \
  --summary-export=loadtest/results/100-users-summary.json \
  loadtest/collab-load-test.js
```

The demo users and seeded documents are separate from the load-test data.
`setup()` creates accounts with `loadtest+<run>.<n>@example.com`; the documents
are deleted at teardown, but the accounts remain. Use a disposable database or
remove them afterwards:

```sql
DELETE FROM users WHERE email LIKE 'loadtest+%@example.com';
```

The cascading foreign keys remove their permissions, operations, refresh
tokens, and any documents they own.

## 100 / 250 / 500 user runs

Run each size as a separate test, with a fresh stack or at least a fresh
baseline. Warm up first, then record the run.

```bash
# 100 users on one document (maximum contention)
k6 run -e BASE_URL=http://localhost:8080 -e USERS=100 -e DURATION=2m \
  --summary-export=loadtest/results/100-users-summary.json \
  loadtest/collab-load-test.js

# 250 users on one document
k6 run -e BASE_URL=http://localhost:8080 -e USERS=250 -e RAMP=45s -e DURATION=3m \
  --summary-export=loadtest/results/250-users-summary.json \
  loadtest/collab-load-test.js

# 500 users spread over five documents (100 collaborators per document)
k6 run -e BASE_URL=http://localhost:8080 -e USERS=500 -e DOCUMENTS=5 \
  -e RAMP=60s -e DURATION=3m \
  --summary-export=loadtest/results/500-users-summary.json \
  loadtest/collab-load-test.js
```

Use `DOCUMENTS=1` for 500 users only if you explicitly want the extreme
single-room fan-out test. The script shards users across documents round-robin,
so `USERS=500 DOCUMENTS=5` gives 100 users per room.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `BASE_URL` | `http://localhost:8080` | REST base URL (gateway) |
| `WS_URL` | `BASE_URL` with `http`→`ws` + `/ws` | Full STOMP WebSocket URL |
| `USERS` | `100` | Realtime VUs / accounts created |
| `DOCUMENTS` | `1` | Number of shared documents |
| `DURATION` | `2m` | Steady-state duration |
| `RAMP` | `30s` | Ramp-up duration |
| `REST_VUS` | `5` | Concurrent REST readers |
| `SEND_INTERVAL_MS` | `5000` | Per-VU edit interval |
| `CURSOR_INTERVAL_MS` | `5000` | Per-VU cursor interval |
| `PASSWORD` | `loadtest123` | Password for generated accounts |
| `RUN_LABEL` | `local` | Label included in document titles |

`DURATION` and `RAMP` accept `s`, `m`, or `h` suffixes. Lower
`SEND_INTERVAL_MS` to increase write pressure; raise it if the load generator
itself is saturated.

## Metrics and interpretation

k6 reports the standard HTTP metrics and these custom metrics:

| Metric | Type | What it means |
| --- | --- | --- |
| `ws_ack_latency` | Trend (ms) | Send-to-ack round trip for accepted operations |
| `ws_ack_success_rate` | Rate | Acks / (acks + errors + unacked operations at close) |
| `ws_error_rate` | Rate | Errors / (acks + errors) |
| `ws_connect_errors` | Counter | Failed handshakes and socket errors |
| `ws_ops_sent` / `ws_ops_acked` | Counter | Operations sent and acknowledged |
| `ws_broadcasts_received` | Counter | Operation broadcasts received on document topics |
| `ws_own_echoes` | Counter | A VU's own operations echoed back on the topic |
| `ws_active_connections` | Gauge | Currently open realtime connections |
| `ws_frames_sent` | Counter | STOMP frames sent |
| `ws_messages_received` | Counter | STOMP messages received |
| `ws_message_bytes` | Counter | Approximate received WebSocket payload bytes |

Useful derived numbers:

- **Throughput:** `ws_ops_acked / steady-state seconds` (accepted edits/s).
- **Ack p95/p99:** directly from `ws_ack_latency`.
- **Message delivery check:** `ws_own_echoes / ws_ops_acked`. It should be close
  to 1 when the topic fan-out is healthy. It is a per-sender echo check, not a
  proof that every other client received every message.
- **Error rate:** `ws_error_rate` and `http_req_failed{scenario:rest}`.
- **REST latency:** `http_req_duration{scenario:rest}`.

The thresholds in the script are pass/fail goals for the test environment, not
claims about this project's performance:

- ack p95 < 1000 ms, p99 < 2500 ms
- ack success > 99%
- WS error rate < 1%
- REST p95 < 500 ms, p99 < 1000 ms, failure rate < 1%

If a threshold fails, report the failure and the environment. Do not remove the
threshold just to make the run green.

## Recording results

Create `loadtest/results/<date>-<size>-users.md` with:

- commit SHA and image tags
- date/time and k6 version
- CPU, memory, and network of the load generator and cluster nodes
- deployment topology (Compose or Kubernetes, backend replicas, HPA state)
- PostgreSQL, Redis, and Kafka deployment details
- command line and all environment variables
- k6 summary (attach the JSON summary)
- notable errors or retries
- whether thresholds passed

Do not copy numbers from another run or from a different machine. A committed
result must be reproducible from the command and environment recorded with it.

## Kubernetes

```bash
kubectl -n collab port-forward svc/gateway 8080:8080
k6 run -e BASE_URL=http://localhost:8080 -e USERS=250 -e DURATION=3m \
  --summary-export=loadtest/results/250-users-summary.json \
  loadtest/collab-load-test.js
```

Port-forwarding adds a local proxy hop; for serious 500-user runs, expose the
gateway through the ingress or a dedicated LoadBalancer and run k6 from another
machine in the same network.

## GitHub Actions

`.github/workflows/load-test.yml` is a manual (`workflow_dispatch`) workflow. It
expects reachable `base_url` and `ws_url` inputs and does not start a stack for
you. This avoids pretending that a CI runner with no deployment is a valid load
test. Provide the URLs of an environment you control, choose 100/250/500 users,
and download the summary artifact.

## Failure modes worth checking

- **401 during handshake:** `BASE_URL`/`WS_URL` point at different deployments,
  or the JWT access TTL expired during a long run (default 15 minutes).
- **All operations rejected with `VERSION_CONFLICT`:** the VU's `baseVersion`
  handling is broken by a proxy or the server is returning errors; inspect
  `/user/queue/errors` frames in the k6 log.
- **Low own-echo ratio:** Redis pub/sub or topic fan-out is dropping messages;
  check `collab_redis_up`, backend logs, and gateway buffering.
- **High REST latency but healthy WS:** the database pool is saturated by the
  REST scenario or setup; reduce `REST_VUS` and rerun.
- **Load generator saturation:** k6 itself uses CPU for JSON parsing and
  fan-out; watch its CPU and run it on a separate host.
