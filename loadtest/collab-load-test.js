import http from 'k6/http';
import ws from 'k6/ws';
import { check, sleep } from 'k6';
import { Counter, Gauge, Rate, Trend } from 'k6/metrics';

/*
 * Realistic collaborative-editing load test.
 *
 * setup() registers USERS accounts, creates DOCUMENTS documents, and shares
 * each document with its assigned users. Each realtime VU then:
 *   - opens a STOMP/WebSocket connection with its JWT
 *   - subscribes to its user queues and the document topic
 *   - joins the document and receives the authoritative init frame
 *   - periodically inserts a unique marker at position 0
 *   - measures the ack round trip and counts topic broadcasts
 *
 * The marker text makes it possible to count how many of a VU's own operations
 * were echoed back on the document topic, which is a useful delivery check.
 *
 * Usage:
 *   k6 run -e USERS=100 -e DURATION=2m loadtest/collab-load-test.js
 *   k6 run -e USERS=250 -e DOCUMENTS=1 -e DURATION=3m loadtest/collab-load-test.js
 *   k6 run -e USERS=500 -e DOCUMENTS=5 -e DURATION=3m loadtest/collab-load-test.js
 *
 * See loadtest/README.md. This script never reports invented numbers; the
 * values come from the k6 run against a real environment.
 */

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const WS_URL = (__ENV.WS_URL || `${BASE_URL.replace(/^http/, 'ws')}/ws`).replace(/\/+$/, '');
const USERS = positiveInt(__ENV.USERS, 100, 'USERS');
const DOCUMENTS = Math.min(positiveInt(__ENV.DOCUMENTS, 1, 'DOCUMENTS'), USERS);
const DURATION = durationString(__ENV.DURATION || '2m', 'DURATION');
const RAMP = durationString(__ENV.RAMP || '30s', 'RAMP');
const REST_VUS = positiveInt(__ENV.REST_VUS, 5, 'REST_VUS');
const SEND_INTERVAL_MS = positiveInt(__ENV.SEND_INTERVAL_MS, 5000, 'SEND_INTERVAL_MS');
const CURSOR_INTERVAL_MS = positiveInt(__ENV.CURSOR_INTERVAL_MS, 5000, 'CURSOR_INTERVAL_MS');
const PASSWORD = __ENV.PASSWORD || 'loadtest123';
const RUN_LABEL = (__ENV.RUN_LABEL || 'local').replace(/[^a-zA-Z0-9_.-]/g, '-').slice(0, 40);

const wsAckLatency = new Trend('ws_ack_latency', true);
const wsAckSuccess = new Rate('ws_ack_success_rate');
const wsErrorRate = new Rate('ws_error_rate');
const wsConnectErrors = new Counter('ws_connect_errors');
const wsFramesSent = new Counter('ws_frames_sent');
const wsMessagesReceived = new Counter('ws_messages_received');
const wsOpsSent = new Counter('ws_ops_sent');
const wsOpsAcked = new Counter('ws_ops_acked');
const wsBroadcasts = new Counter('ws_broadcasts_received');
const wsOwnEchoes = new Counter('ws_own_echoes');
const wsActive = new Gauge('ws_active_connections');
const wsMessageBytes = new Counter('ws_message_bytes');

export const options = {
  setupTimeout: '10m',
  teardownTimeout: '2m',
  scenarios: {
    rest: {
      executor: 'constant-vus',
      vus: REST_VUS,
      duration: DURATION,
      exec: 'restFlow',
      tags: { scenario: 'rest' },
    },
    realtime: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: RAMP, target: USERS },
        { duration: DURATION, target: USERS },
        { duration: '10s', target: 0 },
      ],
      exec: 'wsFlow',
      tags: { scenario: 'realtime' },
      gracefulStop: '30s',
    },
  },
  thresholds: {
    // These are pass/fail goals for the test environment, not benchmark
    // results. Tighten or relax them deliberately after establishing a
    // baseline on your own hardware.
    ws_ack_latency: ['p(95)<1000', 'p(99)<2500'],
    ws_ack_success_rate: ['rate>0.99'],
    ws_error_rate: ['rate<0.01'],
    'http_req_failed{scenario:rest}': ['rate<0.01'],
    'http_req_duration{scenario:rest}': ['p(95)<500', 'p(99)<1000'],
  },
};

export function setup() {
  const runId = `${Date.now()}${Math.floor(Math.random() * 1000)}`;
  const ownerEmail = `loadtest+${runId}.owner@example.com`;
  const ownerUsername = `lt_${runId}_owner`;
  const owner = register(ownerEmail, ownerUsername, 'Load Test Owner');

  const descriptors = [];
  for (let i = 0; i < USERS; i++) {
    descriptors.push({
      email: `loadtest+${runId}.${i}@example.com`,
      username: `lt_${runId}_${i}`,
      displayName: `Load User ${i + 1}`,
    });
  }
  const users = registerBatch(descriptors);

  const usersPerDocument = Math.ceil(USERS / DOCUMENTS);
  const documents = [];
  for (let d = 0; d < DOCUMENTS; d++) {
    const title = `Load test ${RUN_LABEL} ${runId} #${d + 1}`;
    const document = createDocument(owner.accessToken, title);
    const assigned = users.slice(d * usersPerDocument, (d + 1) * usersPerDocument);
    shareBatch(owner.accessToken, document.id, assigned);
    documents.push({ id: document.id, users: assigned });
  }

  console.log(
    `setup complete: ${USERS} users, ${DOCUMENTS} document(s), run ${runId}`,
  );
  return {
    runId,
    ownerToken: owner.accessToken,
    documents,
  };
}

export function teardown(data) {
  if (!data || !data.documents) {
    return;
  }
  for (const document of data.documents) {
    const response = http.del(`${BASE_URL}/api/documents/${document.id}`, null, {
      headers: authHeaders(data.ownerToken),
      tags: { phase: 'teardown' },
    });
    if (response.status !== 204 && response.status !== 404) {
      console.warn(`teardown: delete ${document.id} returned ${response.status}`);
    }
  }
}

export function restFlow(data) {
  const document = data.documents[(__VU - 1) % data.documents.length];
  const user = document.users[(__VU - 1) % document.users.length];
  if (!user) {
    return;
  }

  const headers = authHeaders(user.token);
  const list = http.get(`${BASE_URL}/api/documents?q=Load`, {
    headers,
    tags: { name: 'GET /api/documents' },
  });
  check(list, { 'document list is 200': (r) => r.status === 200 });

  const detail = http.get(`${BASE_URL}/api/documents/${document.id}`, {
    headers,
    tags: { name: 'GET /api/documents/{id}' },
  });
  check(detail, { 'document detail is 200': (r) => r.status === 200 });

  sleep(1 + Math.random());
}

export function wsFlow(data) {
  const documentIndex = (__VU - 1) % data.documents.length;
  const document = data.documents[documentIndex];
  const userIndex = Math.floor((__VU - 1) / data.documents.length) % document.users.length;
  const user = document.users[userIndex];
  if (!user) {
    wsConnectErrors.add(1);
    return;
  }

  const clientId = `k6-${data.runId}-${__VU}`;
  const markerPrefix = `[k6:${__VU}:`;
  const pending = {};
  let version = 1;
  let joined = false;
  let operationSequence = 0;
  let operationTimer = null;
  let cursorTimer = null;
  let heartbeatTimer = null;

  const response = ws.connect(
    `${WS_URL}?token=${encodeURIComponent(user.token)}`,
    { tags: { scenario: 'realtime' } },
    (socket) => {
      wsActive.add(1);

      socket.on('open', () => {
        sendFrame(socket, 'CONNECT', {
          'accept-version': '1.2',
          'heart-beat': '0,0',
          host: 'collab',
        });
      });

      socket.on('message', (raw) => {
        wsMessagesReceived.add(1);
        wsMessageBytes.add(String(raw).length);
        const frame = parseFrame(raw);
        if (!frame) {
          return;
        }

        if (frame.command === 'CONNECTED') {
          subscribe(socket, 'sub-init', '/user/queue/init');
          subscribe(socket, 'sub-ack', '/user/queue/ack');
          subscribe(socket, 'sub-errors', '/user/queue/errors');
          subscribe(socket, 'sub-resync', '/user/queue/resync');
          subscribe(socket, 'sub-topic', `/topic/documents/${document.id}`);
          sendJson(socket, `/app/documents/${document.id}/join`, {});
          return;
        }

        if (frame.command === 'ERROR') {
          wsErrorRate.add(true);
          wsAckSuccess.add(false);
          return;
        }

        if (frame.command !== 'MESSAGE') {
          return;
        }

        let body;
        try {
          body = JSON.parse(frame.body);
        } catch (error) {
          return;
        }

        // Spring may expose either the logical /user/queue/... destination or
        // its resolved broker destination, so dispatch on the payload type.
        if (body.type === 'init') {
          version = Math.max(1, Number(body.version) || 1);
          if (!joined) {
            joined = true;
            operationTimer = socket.setInterval(() => {
              sendOperation(socket, document.id, clientId, markerPrefix, pending, version, ++operationSequence);
            }, SEND_INTERVAL_MS);
            cursorTimer = socket.setInterval(() => {
              sendJson(socket, `/app/documents/${document.id}/cursor`, {
                index: 0,
                length: 0,
              });
            }, CURSOR_INTERVAL_MS);
            heartbeatTimer = socket.setInterval(() => {
              sendJson(socket, `/app/documents/${document.id}/heartbeat`, {});
            }, 10000);
          }
          return;
        }

        if (body.type === 'ack') {
          const sentAt = pending[body.operationId];
          if (sentAt) {
            delete pending[body.operationId];
            wsAckLatency.add(Date.now() - sentAt);
            wsOpsAcked.add(1);
          }
          version = Math.max(version, Number(body.version) || version);
          wsAckSuccess.add(true);
          wsErrorRate.add(false);
          return;
        }

        if (body.type === 'error') {
          wsErrorRate.add(true);
          wsAckSuccess.add(false);
          if (body.currentVersion) {
            version = Math.max(version, Number(body.currentVersion));
          }
          return;
        }

        if (body.type === 'resync') {
          version = Math.max(version, Number(body.version) || version);
          return;
        }

        if (body.type === 'operation') {
          wsBroadcasts.add(1);
          version = Math.max(version, Number(body.version) || version);
          const insert = body.delta && body.delta[0] && body.delta[0].insert;
          if (body.clientId === clientId && typeof insert === 'string' && insert.startsWith(markerPrefix)) {
            wsOwnEchoes.add(1);
          }
        }
      });

      socket.on('close', () => {
        wsActive.add(-1);
        clearTimer(socket, operationTimer);
        clearTimer(socket, cursorTimer);
        clearTimer(socket, heartbeatTimer);
        for (const operationId of Object.keys(pending)) {
          delete pending[operationId];
          wsAckSuccess.add(false);
        }
      });

      socket.on('error', () => {
        wsConnectErrors.add(1);
        wsErrorRate.add(true);
        wsAckSuccess.add(false);
      });
    },
  );

  if (response.status !== 101) {
    wsConnectErrors.add(1);
    wsErrorRate.add(true);
    wsAckSuccess.add(false);
    console.warn(`WebSocket handshake failed: ${response.status} ${response.error || ''}`);
  }
}

function sendOperation(socket, documentId, clientId, markerPrefix, pending, version, sequence) {
  const operationId = uuid();
  pending[operationId] = Date.now();
  wsOpsSent.add(1);
  sendJson(socket, `/app/documents/${documentId}/operation`, {
    operationId,
    baseVersion: Math.max(1, version),
    delta: [{ insert: `${markerPrefix}${sequence}]` }],
    clientId,
  });
}

function subscribe(socket, id, destination) {
  sendFrame(socket, 'SUBSCRIBE', {
    id,
    destination,
    ack: 'auto',
  });
}

function sendJson(socket, destination, payload) {
  sendFrame(
    socket,
    'SEND',
    {
      destination,
      'content-type': 'application/json',
    },
    JSON.stringify(payload),
  );
}

function sendFrame(socket, command, headers, body) {
  let frame = `${command}\n`;
  for (const key of Object.keys(headers)) {
    frame += `${key}:${headers[key]}\n`;
  }
  frame += '\n';
  if (body !== undefined && body !== null) {
    frame += body;
  }
  frame += '\u0000';
  socket.send(frame);
  wsFramesSent.add(1);
}

function parseFrame(raw) {
  if (!raw) {
    return null;
  }
  let text = String(raw).replace(/\r\n/g, '\n').replace(/^\n+/, '');
  if (!text) {
    return null;
  }
  const nullIndex = text.indexOf('\u0000');
  if (nullIndex >= 0) {
    text = text.slice(0, nullIndex);
  }
  const separator = text.indexOf('\n\n');
  const head = separator >= 0 ? text.slice(0, separator) : text;
  const body = separator >= 0 ? text.slice(separator + 2) : '';
  const lines = head.split('\n');
  const command = (lines.shift() || '').trim();
  if (!command) {
    return null;
  }
  const headers = {};
  for (const line of lines) {
    const colon = line.indexOf(':');
    if (colon > 0) {
      headers[line.slice(0, colon).trim()] = line.slice(colon + 1).trim();
    }
  }
  return { command, headers, body };
}

function clearTimer(socket, timer) {
  if (timer === null) {
    return;
  }
  try {
    socket.clearInterval(timer);
  } catch (error) {
    // The socket may already be closed; k6 will clean up its timers.
  }
}

function register(email, username, displayName) {
  const response = http.post(
    `${BASE_URL}/api/auth/register`,
    JSON.stringify({ email, username, displayName, password: PASSWORD }),
    {
      headers: { 'Content-Type': 'application/json' },
      tags: { phase: 'setup' },
    },
  );
  if (response.status !== 201) {
    throw new Error(`register ${email} failed: ${response.status} ${response.body}`);
  }
  return response.json();
}

function registerBatch(descriptors) {
  const requests = descriptors.map((descriptor) => ({
    method: 'POST',
    url: `${BASE_URL}/api/auth/register`,
    body: JSON.stringify({ ...descriptor, password: PASSWORD }),
    params: {
      headers: { 'Content-Type': 'application/json' },
      tags: { phase: 'setup' },
    },
  }));
  const responses = http.batch(requests);
  return responses.map((response, index) => {
    if (response.status !== 201) {
      throw new Error(
        `register ${descriptors[index].email} failed: ${response.status} ${response.body}`,
      );
    }
    const auth = response.json();
    return {
      email: descriptors[index].email,
      token: auth.accessToken,
    };
  });
}

function createDocument(token, title) {
  const response = http.post(
    `${BASE_URL}/api/documents`,
    JSON.stringify({
      title,
      content: [{ insert: 'Load test document\n' }],
    }),
    {
      headers: authHeaders(token),
      tags: { phase: 'setup' },
    },
  );
  if (response.status !== 201) {
    throw new Error(`create document failed: ${response.status} ${response.body}`);
  }
  return response.json();
}

function shareBatch(token, documentId, users) {
  const requests = users.map((user) => ({
    method: 'POST',
    url: `${BASE_URL}/api/documents/${documentId}/share`,
    body: JSON.stringify({ email: user.email, role: 'EDITOR' }),
    params: {
      headers: authHeaders(token),
      tags: { phase: 'setup' },
    },
  }));
  const responses = http.batch(requests);
  responses.forEach((response, index) => {
    if (response.status !== 200) {
      throw new Error(
        `share with ${users[index].email} failed: ${response.status} ${response.body}`,
      );
    }
  });
}

function authHeaders(token) {
  return {
    Authorization: `Bearer ${token}`,
    'Content-Type': 'application/json',
  };
}

function uuid() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (character) => {
    const random = (Math.random() * 16) | 0;
    const value = character === 'x' ? random : (random & 0x3) | 0x8;
    return value.toString(16);
  });
}

function positiveInt(value, fallback, name) {
  if (value === undefined || value === '') {
    return fallback;
  }
  const parsed = Number(value);
  if (!Number.isInteger(parsed) || parsed <= 0) {
    throw new Error(`${name} must be a positive integer`);
  }
  return parsed;
}

function durationString(value, name) {
  if (!/^\d+[smh]$/.test(value)) {
    throw new Error(`${name} must look like 30s, 2m, or 1h`);
  }
  return value;
}
