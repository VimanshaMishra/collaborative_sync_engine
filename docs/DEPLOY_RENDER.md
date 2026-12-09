# Deploy on Render

The repository includes a [Render Blueprint](../render.yaml) that deploys a
public, single-node version of the app. Render builds the Spring Boot API from
`backend/Dockerfile`, publishes the React app as a static site, and provisions
PostgreSQL and Redis-compatible Key Value.

| Resource | Blueprint name | Default plan | Public URL |
| --- | --- | --- | --- |
| React frontend (static site) | `vimansha-collab-web` | Free | <https://vimansha-collab-web.onrender.com> |
| Spring Boot API | `vimansha-collab-api` | Free | <https://vimansha-collab-api.onrender.com> |
| PostgreSQL 16 | `vimansha-collab-db` | Free | private |
| Redis (Key Value) | `vimansha-collab-redis` | Free | private |

The frontend calls the API directly over HTTPS/WSS. There is no nginx gateway
because the static site cannot proxy requests.

## What differs from the full stack

The Render blueprint is intentionally smaller than `docker-compose.yml`:

- **One backend node**, not three. `ROUTING_ENABLED=false` and `COLLAB_NODES`
  contains only that node.
- **Kafka is disabled** (`KAFKA_ENABLED=false`). Edits, acks, presence, version
  history, and recovery from the PostgreSQL operation log still work. Periodic
  Kafka-driven snapshots are not created, and recovery reports `DATABASE`
  instead of `KAFKA`.
- **No nginx gateway** and no Prometheus/Grafana. The API is public, so use
  Render's logs and metrics while the service is on a paid plan.
- **Render Key Value** replaces the Redis container. Presence and pub/sub work;
  a Key Value restart can drop presence until clients send the next heartbeat.
- **Cross-origin frontend**: the static site calls `https://<api-host>/api` and
  `wss://<api-host>/ws`, with CORS enabled on the API.

## Deploy

1. Push this repository to GitHub. The Blueprint expects `render.yaml` on the
   deployed branch (`main`).
2. In the [Render Dashboard](https://dashboard.render.com), select **New >
   Blueprint**, connect GitHub, and choose this repository.
3. Apply the Blueprint. There are no secrets to enter: Render generates
   `JWT_SECRET`, and database credentials come from the managed database.
4. Wait for the first deploy. The API's Maven/Docker build usually takes
   5–10 minutes; the static site is much faster.
5. Open <https://vimansha-collab-web.onrender.com>. Either create an account or
   use a seeded demo account:

   | Email | Password |
   | --- | --- |
   | `alice@example.com` | `password123` |
   | `bob@example.com` | `password123` |
   | `carol@example.com` | `password123` |

### If the generated URLs differ

Render appends a suffix when an `onrender.com` name is already taken. The
frontend is built with the API host from the backend's
`RENDER_EXTERNAL_HOSTNAME`, so API calls keep working automatically. Only
`FRONTEND_URL` (used in invite links) is a fixed reference. If the frontend URL
changed, update `FRONTEND_URL` on the API service in the Render dashboard (or in
`render.yaml`) and redeploy.

The CORS allow-list is currently `https://*.onrender.com` plus localhost so the
first deploy works regardless of the suffix. After the URL is known, tighten it
to the exact frontend origin in `render.yaml`.

## Free-plan limits

Render's free instances are suitable for a demo, not production:

- The API **sleeps after 15 minutes** without requests or WebSocket traffic.
  The next request triggers a cold start that takes about a minute.
- Free PostgreSQL **expires 30 days after creation** and has a 1 GB disk with no
  backups. Before it expires, upgrade it to a paid plan; Render keeps the data
  when you upgrade and gives a 14-day grace period after expiry. After the grace
  period the database is deleted.
- Free Key Value is memory-only (25 MB). Data is lost on restart; that only
  affects presence/pub/sub state here.
- Each workspace gets 750 free instance hours per month, and outbound bandwidth
  and build minutes are metered. See [Render's free-tier page](https://render.com/docs/free).

## Make it always-on

Upgrade these resources in the Render dashboard (**Settings > Instance Type**)
or change the `plan` values in `render.yaml` and sync the Blueprint:

| Resource | Suggested paid plan | Why |
| --- | --- | --- |
| API | `0.5c-512mb` or larger | Removes sleep and gives more CPU for Spring Boot. |
| PostgreSQL | `0.5c-1g` | Removes the 30-day expiry and enables backups. |
| Key Value | `256mb` (optional) | Persistence and more memory. |

The backend is tuned for 512 MB with `JAVA_MAX_RAM_PERCENTAGE=60`,
`-XX:+UseSerialGC`, and `DB_POOL_SIZE=5`. If you move to a larger instance, raise
`JAVA_MAX_RAM_PERCENTAGE` (75 is the Docker default) and `DB_POOL_SIZE`
accordingly.

## Configuration

All application settings remain environment variables. The blueprint sets the
Render-specific ones:

| Variable | Source / value |
| --- | --- |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | Render PostgreSQL properties |
| `DB_POOL_SIZE` | `5` |
| `REDIS_HOST`, `REDIS_PORT` | Render Key Value properties |
| `KAFKA_ENABLED` | `false` |
| `NODE_ID`, `COLLAB_NODES` | `vimansha-collab-api` |
| `ROUTING_ENABLED` | `false` |
| `JWT_SECRET` | generated by Render |
| `SEED_DEMO` | `true` |
| `FRONTEND_URL` | `https://vimansha-collab-web.onrender.com` (invite links) |
| `CORS_ALLOWED_ORIGINS` | `https://*.onrender.com,http://localhost:5173,http://localhost:3000` |
| `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE` | `health,info` |
| `MANAGEMENT_ENDPOINT_HEALTH_SHOW_DETAILS` | `never` |
| `JAVA_MAX_RAM_PERCENTAGE` | `60` |
| `JAVA_OPTS` | `-XX:+UseSerialGC -Xss512k` |

To disable the seeded demo accounts, set `SEED_DEMO=false` and redeploy. Seeding
only runs when the database has no users, so existing demo users are not removed
by the switch.

`JWT_SECRET` is generated once and retained by Render. Rotating it logs every
user out.

## Security notes

This is a public demo deployment:

- Demo account passwords are intentionally public. Set `SEED_DEMO=false` and use
  your own accounts if the data matters.
- Swagger UI is publicly reachable on the API. Actuator exposure is limited to
  `health,info`, and health details are hidden.
- The application does not implement rate limiting, a WAF, or abuse controls.
  Put it behind Cloudflare or an ingress with rate limits before treating it as
  production.
- The API always runs migrations at startup; keep a single API instance until
  you have a migration strategy for multiple nodes.

## Verify a deployment

Run the repeatable smoke test. It creates a temporary document and deletes it
on exit:

```bash
./scripts/smoke-test-render.sh
```

It checks health, login, document CRUD, version history and restore, sharing,
recovery, CORS, WebSocket auth and origin rules, SPA routing, security headers,
and the production bundle's API URLs. Override `API_BASE_URL`, `WEB_BASE_URL`,
`DEMO_EMAIL`, or `DEMO_PASSWORD` to test another deployment.

For individual checks:

```bash
API=https://vimansha-collab-api.onrender.com

curl -fsS "$API/actuator/health/readiness"
curl -fsS "$API/v3/api-docs" >/dev/null
curl -fsS -X POST "$API/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"identifier":"alice@example.com","password":"password123"}'
```

Then open the frontend in two browser profiles, sign in as Alice and Bob, open
the same document, and edit. Presence avatars and remote cursors should appear.

## Troubleshooting

| Symptom | Likely cause / fix |
| --- | --- |
| First request takes ~1 minute | Free API spun down. Upgrade the API plan to keep it warm. |
| `502` during deploy | The API has not passed its health check yet. Check **Logs**; the first boot runs Flyway and can take a while on 0.1 CPU. |
| Browser CORS error | `CORS_ALLOWED_ORIGINS` does not match the static site origin. Update it and redeploy the API. |
| WebSocket fails, REST works | Check the browser console for the `wss://` URL and confirm the STOMP handshake origin is allowed. |
| API restarts with `OutOfMemoryError` | Lower `JAVA_MAX_RAM_PERCENTAGE` or upgrade the instance. |
| Database unreachable after 30 days | The free database expired. Upgrade it within the 14-day grace period. |
| Blueprint says a name is taken | Render may suffix the `onrender.com` URL. Update `FRONTEND_URL` / CORS after the deploy. |
| Invite links point at the wrong host | Update `FRONTEND_URL` on the API service to the final static-site URL. |

## Redeploying

Every push to `main` triggers both services (`autoDeployTrigger: commit`).
Changes to `render.yaml` are applied with **Blueprints > Sync** in the dashboard.

To go back to the full three-node stack with Kafka and monitoring, use
`docker compose` on a VPS or the `k8s/` bundle instead; see the main
[README](../README.md#deployment).
