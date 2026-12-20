# API and WebSocket reference

Base URL in Docker Compose: `http://localhost:8080` (gateway) or
`http://localhost:3000` (frontend proxy). Kubernetes with the sample ingress:
`http://collab.local`.

All REST endpoints except auth, health, metrics, and API docs require:

```http
Authorization: Bearer <accessToken>
Content-Type: application/json
```

OpenAPI is available on each backend node at `/v3/api-docs` and Swagger UI at
`/swagger-ui.html`. In Docker Compose use <http://localhost:8081/swagger-ui.html>;
the gateway only routes `/api` and `/ws`.

## Errors

Errors use a consistent JSON shape:

```json
{
  "timestamp": "2026-11-27T10:15:30.123Z",
  "status": 409,
  "code": "RESYNC_REQUIRED",
  "message": "Client version 3 is not valid for document version 9",
  "path": "/api/documents/6f0b.../versions",
  "fields": null
}
```

| Status | Code | Meaning |
| --- | --- | --- |
| 400 | `BAD_REQUEST` | Invalid input or operation |
| 400 | `VALIDATION_FAILED` | Bean-validation failure; `fields` maps field → message |
| 400 | `MALFORMED_REQUEST` | Unreadable JSON or invalid Delta |
| 400 | `INVALID_OPERATION` | OT validation failure |
| 401 | `UNAUTHORIZED` | Missing, expired, or invalid token |
| 403 | `FORBIDDEN` | Authenticated but insufficient role |
| 404 | `NOT_FOUND` | Document, version, invite, or collaborator not found |
| 409 | `CONFLICT` | Duplicate email/username, ownership conflict, data race |
| 409 | `RESYNC_REQUIRED` | Stale operation; response includes the current version |

## Delta format

Content and operations use the Quill Delta array format. A document must end
with a newline. Inserts and retains may carry inline attributes.

```json
[
  { "insert": "Project notes\n", "attributes": { "bold": true } },
  { "insert": "Owner: " },
  { "insert": "alice", "attributes": { "italic": true, "color": "#4f46e5" } },
  { "insert": "\n" }
]
```

Operations:

```json
[
  { "retain": 14 },
  { "delete": 3 },
  { "insert": "new text", "attributes": { "underline": true } }
]
```

There is no separate `replace` component in the Delta wire format. A
replacement is expressed as a `delete` followed by an `insert` at the same
position, optionally with `retain` components around them. The server's OT
engine applies that sequence like any other edit; clients may send both
components in one operation.

## Authentication

### Register

`POST /api/auth/register`

```json
{
  "email": "alice@example.com",
  "username": "alice",
  "displayName": "Alice",
  "password": "password123"
}
```

`201 Created`:

```json
{
  "accessToken": "<jwt>",
  "refreshToken": "<opaque-token>",
  "expiresInSeconds": 900,
  "user": {
    "id": "0f3a...",
    "email": "alice@example.com",
    "username": "alice",
    "displayName": "Alice",
    "avatarColor": "#4f46e5"
  }
}
```

Constraints: email valid and ≤255 chars; username 3–50 chars matching
`[a-zA-Z0-9_.-]+`; display name 2–100; password 8–100. Email and username are
case-insensitive unique.

### Login

`POST /api/auth/login`

```json
{ "identifier": "alice@example.com", "password": "password123" }
```

`identifier` accepts either the email or the username. Returns the same
`AuthResponse` shape. Invalid credentials return `401 UNAUTHORIZED`.

### Refresh

`POST /api/auth/refresh`

```json
{ "refreshToken": "<opaque-token>" }
```

Refresh tokens are single-use and rotated. The old token is revoked before a
new pair is issued. An expired or reused token returns `401`.

### Logout

`POST /api/auth/logout` with `{ "refreshToken": "..." }` returns `204 No
Content`. Access tokens remain valid until they expire (default 15 minutes);
refresh tokens are revoked immediately.

### Current user

`GET /api/auth/me` → `UserResponse`.

## Documents

### List documents

`GET /api/documents?q=<optional search>`

Returns documents the caller can view, ordered by last access/update. Search is
applied to the title. `lastAccessedAt` is updated when the document is fetched.

```json
[
  {
    "id": "6f0b...",
    "title": "Roadmap",
    "version": 12,
    "role": "OWNER",
    "owner": { "id": "...", "email": "...", "username": "...", "displayName": "...", "avatarColor": "#..." },
    "createdAt": "2026-11-20T09:00:00Z",
    "updatedAt": "2026-11-27T10:00:00Z",
    "lastAccessedAt": "2026-11-27T09:59:00Z",
    "shared": false
  }
]
```

### Create document

`POST /api/documents`

```json
{
  "title": "Roadmap",
  "content": [{ "insert": "Roadmap\n" }]
}
```

`title` and `content` are optional. The server normalizes the content to a
valid insert-only Delta and creates the initial version and snapshot. The
creator becomes `OWNER`. `201 Created` returns a full `DocumentResponse`:

```json
{
  "id": "6f0b...",
  "title": "Roadmap",
  "version": 1,
  "role": "OWNER",
  "owner": { "...": "..." },
  "lastEditedBy": { "...": "..." },
  "content": [{ "insert": "Roadmap\n" }],
  "createdAt": "...",
  "updatedAt": "...",
  "collaborators": [
    { "userId": "...", "email": "...", "username": "...", "displayName": "...", "avatarColor": "#...", "role": "OWNER", "lastAccessedAt": null }
  ]
}
```

### Get document

`GET /api/documents/{documentId}`

Returns `DocumentResponse` and updates the caller's `lastAccessedAt`. Requires
at least `VIEWER`.

### Update document

`PUT /api/documents/{documentId}`

```json
{
  "title": "Roadmap Q1",
  "content": [{ "insert": "Updated content\n" }]
}
```

At least one field is required. A content update is **not** a blind overwrite:
the server diffs the supplied content against the current content and applies
the diff as a normal OT operation. This keeps connected clients synchronized
and preserves version history. Requires `EDITOR`.

### Delete document

`DELETE /api/documents/{documentId}` → `204 No Content`. Requires `OWNER`.
Connected clients receive a `document-deleted` topic frame.

## Sharing and invites

### Share with a known user

`POST /api/documents/{documentId}/share`

```json
{ "email": "bob@example.com", "role": "EDITOR" }
```

`role` is `EDITOR` or `VIEWER` (`OWNER` cannot be granted). The owner is
implicitly an owner. If the email belongs to an existing user, the response is:

```json
{
  "type": "collaborator",
  "collaborator": {
    "userId": "...",
    "email": "bob@example.com",
    "username": "bob",
    "displayName": "Bob",
    "avatarColor": "#...",
    "role": "EDITOR",
    "lastAccessedAt": null
  },
  "inviteToken": null,
  "inviteUrl": null,
  "expiresAt": null
}
```

### Create an invite link

Omit `email`, or use an email that does not have an account yet:

```json
{ "role": "EDITOR", "expiresInHours": 48 }
```

`expiresInHours` is 1–720. Response:

```json
{
  "type": "invite",
  "collaborator": null,
  "inviteToken": "v1_...",
  "inviteUrl": "http://localhost:3000/invite/v1_...",
  "expiresAt": "2026-11-29T10:00:00Z"
}
```

### List collaborators

`GET /api/documents/{documentId}/collaborators` → array of
`CollaboratorResponse`. Requires `VIEWER`.

### Remove collaborator

`DELETE /api/documents/{documentId}/collaborators/{userId}` → `204 No Content`.
Requires `OWNER`. The owner cannot be removed.

### Preview and accept an invite

- `GET /api/invites/{token}` → `{ documentId, title, role, expiresAt, alreadyCollaborator }`
- `POST /api/invites/{token}/accept` → `{ documentId, title, role }`

The caller must be authenticated. Accepting an expired or unknown token returns
`404`. Accepting twice is idempotent for the existing permission.

## Versions

### List versions

`GET /api/documents/{documentId}/versions` → newest first:

```json
[
  {
    "id": "a1...",
    "version": 10,
    "label": "Autosave v10",
    "createdBy": { "...": "..." },
    "createdAt": "2026-11-27T10:00:00Z"
  }
]
```

Automatic checkpoints are written every `VERSION_INTERVAL` operations (default
10), at document creation, and on restore. Manual checkpoints are also possible.

### Create a manual checkpoint

`POST /api/documents/{documentId}/versions`

```json
{ "label": "Before redesign" }
```

`label` is optional and ≤255 chars. `201 Created` returns `VersionDetail`:

```json
{
  "id": "a1...",
  "version": 12,
  "label": "Before redesign",
  "content": [{ "insert": "Current content\n" }],
  "createdAt": "..."
}
```

Requires `EDITOR`.

### Get a version

`GET /api/documents/{documentId}/versions/{versionId}` → `VersionDetail`.
Requires `VIEWER`.

### Restore a version

`POST /api/documents/{documentId}/versions/{versionId}/restore` → updated
`DocumentResponse`.

Restore computes a diff from current content to the selected version and applies
it as a normal OT operation. Connected clients see the restore live. A new
"Restored vN" checkpoint is appended; old versions are never rewritten.
Requires `EDITOR`.

## Recovery

### Preview recovery

`GET /api/documents/{documentId}/recovery`

Compares the stored document with the state reconstructed from the latest
snapshot plus later Kafka events (or the PostgreSQL operation log). No writes.

```json
{
  "documentId": "6f0b...",
  "title": "Roadmap",
  "currentVersion": 42,
  "snapshotVersion": 40,
  "recoveredVersion": 42,
  "source": "KAFKA",
  "eventsReplayed": 2,
  "matchesCurrent": true,
  "repaired": false,
  "newVersion": 42,
  "message": "Document state matches the recovered state"
}
```

`source` is one of `KAFKA`, `DATABASE`, `SNAPSHOT`, or `DATABASE_CURRENT`.
Requires `VIEWER`.

### Repair a document

`POST /api/documents/{documentId}/recovery` → `RecoveryReport`.

If the recovered state differs, the server computes the diff and applies it as
a normal OT operation, then writes a fresh snapshot. Requires `EDITOR`.
Connected clients receive the repair live. If history is incomplete, the
endpoint returns `409 CONFLICT` rather than guessing.

## System

`GET /api/system/info` (authenticated):

```json
{
  "nodeId": "backend-1",
  "liveNodes": ["backend-1", "backend-2", "backend-3"],
  "configuredNodes": ["backend-1", "backend-2", "backend-3"],
  "routingEnabled": true,
  "kafkaEnabled": true,
  "snapshotInterval": 50,
  "versionInterval": 10,
  "presenceTtlSeconds": 30
}
```

Health and metrics are public on each backend node, for example
`http://localhost:8081/actuator/health` in Docker Compose. The gateway exposes
only `/healthz`.

- `GET /actuator/health` (overall), `/actuator/health/liveness`,
  `/actuator/health/readiness`
- `GET /actuator/prometheus` (Prometheus text format)
- `GET /actuator/info`

## WebSocket / STOMP

### Handshake

```
ws://localhost:8080/ws?token=<accessToken>
wss://collab.example.com/ws?token=<accessToken>
```

Native clients may instead send `Authorization: Bearer <accessToken>` on the
WebSocket handshake. Browsers cannot set custom headers, so the query parameter
is the browser path. The handshake rejects missing/invalid tokens with `401`.

The endpoint speaks STOMP 1.2. Example with `@stomp/stompjs`:

```ts
const client = new Client({
  brokerURL: `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws?token=${token}`,
  reconnectDelay: 3000,
  heartbeatIncoming: 10000,
  heartbeatOutgoing: 10000,
});
client.activate();
```

### Subscribe

After `CONNECTED`, subscribe to:

| Destination | Frames |
| --- | --- |
| `/user/queue/init` | Join acknowledgement with authoritative content |
| `/user/queue/ack` | Accepted operation acknowledgement |
| `/user/queue/errors` | Structured errors |
| `/user/queue/resync` | Full content after a stale operation |
| `/topic/documents/{documentId}` | Operations, presence, cursors, deletion |

The server authorizes subscriptions. A user may only subscribe to a document
topic if they have at least `VIEWER` access. Sends directly to `/topic/**` are
rejected; clients must use `/app/**`.

### Application destinations

| Destination | Payload | Purpose |
| --- | --- | --- |
| `/app/documents/{id}/join` | `{}` | Register the session and receive `init` |
| `/app/documents/{id}/operation` | `ClientOperation` | Submit an edit |
| `/app/documents/{id}/cursor` | `{ "index": 12, "length": 0 }` | Broadcast selection |
| `/app/documents/{id}/heartbeat` | `{}` | Refresh presence TTL |
| `/app/documents/{id}/leave` | `{}` | Leave the room without closing the socket |

`join` must be sent before operations, cursors, or heartbeats. The session
registry is per connection; a reconnect must join again.

### Client operation

```json
{
  "operationId": "9b0e3a3e-6f1a-4f4e-8f0d-2b6a5c1d7e11",
  "baseVersion": 12,
  "clientId": "browser-7f3c...",
  "delta": [{ "retain": 4 }, { "insert": "hello" }]
}
```

- `operationId` is a UUID and is the idempotency key. Retrying the same id
  returns the original accepted result.
- `baseVersion` is the document version the delta was created against. It must
  be ≥1 and ≤ the current version.
- `clientId` is a stable per-tab identifier. It is required for deterministic
  tie-breaking of concurrent inserts. Maximum 100 characters. Formatting
  conflicts use server commit order, with the later operation winning.
- The delta must not be empty or a no-op.

### Server frames

#### init

```json
{
  "type": "init",
  "documentId": "6f0b...",
  "version": 12,
  "content": [{ "insert": "Roadmap\n" }],
  "users": [
    {
      "userId": "0f3a...",
      "displayName": "Alice",
      "avatarColor": "#4f46e5",
      "sessionId": "s1",
      "joinedAt": "2026-11-27T10:00:00Z"
    }
  ],
  "sessionId": "s1"
}
```

#### ack

```json
{
  "type": "ack",
  "operationId": "9b0e3a3e-...",
  "version": 13,
  "delta": [{ "retain": 4 }, { "insert": "hello" }]
}
```

The ack contains the transformed delta as applied to the authoritative state.
Clients update their server snapshot with it, not with their original delta.

#### operation broadcast

```json
{
  "type": "operation",
  "documentId": "6f0b...",
  "version": 13,
  "operationId": "9b0e3a3e-...",
  "clientId": "browser-7f3c...",
  "userId": "0f3a...",
  "baseVersion": 12,
  "delta": [{ "retain": 4 }, { "insert": "hello" }],
  "timestamp": "2026-11-27T10:00:01Z"
}
```

The sender also receives its own operation on the topic. Clients must use the
`version` sequence to detect gaps: if `version !== localVersion + 1`, request a
resync.

#### error

```json
{
  "type": "error",
  "code": "RESYNC_REQUIRED",
  "message": "Client version 3 is not valid for document version 9",
  "currentVersion": 9
}
```

Codes include `BAD_REQUEST`, `FORBIDDEN`, `NOT_FOUND`, `CONFLICT`,
`RESYNC_REQUIRED`, `INVALID_OPERATION`, and `INTERNAL_ERROR`.

#### resync

Sent before an error when the server can load the current state:

```json
{
  "type": "resync",
  "documentId": "6f0b...",
  "version": 9,
  "content": [{ "insert": "Current authoritative content\n" }]
}
```

Clients should replace the editor content, clear in-flight state, and continue
from `version`.

#### presence

```json
{
  "type": "presence",
  "documentId": "6f0b...",
  "users": [
    { "userId": "0f3a...", "displayName": "Alice", "avatarColor": "#4f46e5", "sessionId": "s1", "joinedAt": "..." }
  ],
  "originNode": "backend-1"
}
```

Broadcast on join, leave, and heartbeat-driven changes. The server deduplicates
by user for display, so multiple tabs appear once.

#### cursor

```json
{
  "type": "cursor",
  "documentId": "6f0b...",
  "userId": "0f3a...",
  "displayName": "Alice",
  "avatarColor": "#4f46e5",
  "sessionId": "s1",
  "index": 12,
  "length": 0,
  "originNode": "backend-1"
}
```

`index` is a character offset in the Quill document; `length` is the selection
length. Cursors are throttled by the client and are not persisted.

#### document-deleted

```json
{ "type": "document-deleted", "documentId": "6f0b..." }
```

Sent to all viewers when the owner deletes the document.

### STOMP frame example

```text
CONNECT
accept-version:1.2
heart-beat:10000,10000
host:collab

\0
```

```text
SUBSCRIBE
id:sub-init
destination:/user/queue/init
ack:auto

\0
```

```text
SEND
destination:/app/documents/6f0b.../join
content-type:application/json

{}
\0
```

The server sends `MESSAGE` frames with `destination`, `message-id`,
`subscription`, `content-type`, and the JSON body. `\0` is the NUL terminator.

## Permissions matrix

| Action | OWNER | EDITOR | VIEWER |
| --- | --- | --- | --- |
| View document / versions | yes | yes | yes |
| Receive live operations | yes | yes | yes |
| Send operations | yes | yes | no |
| Create manual checkpoint | yes | yes | no |
| Restore a version | yes | yes | no |
| Repair recovery state | yes | yes | no |
| Share / remove collaborators | yes | no | no |
| Delete document | yes | no | no |

## Idempotency and ordering

- `operationId` is unique in `document_operations`. A duplicate returns the
  stored transformed delta and version with `duplicate=true` internally; the
  client still receives a normal ack.
- Document versions are contiguous per document and assigned under the row
  lock. Gaps indicate a lost frame or incomplete history and trigger resync.
- Kafka uses the document id as the message key, so per-document event order is
  preserved on one partition.
- Refresh tokens are single-use; a retried refresh with the old token fails.
