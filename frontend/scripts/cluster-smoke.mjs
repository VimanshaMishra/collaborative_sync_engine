// Node 22.4+ with built-in WebSocket. Run only on a disposable local Compose stack.
import { Client } from '@stomp/stompjs';
import assert from 'node:assert/strict';
import { setTimeout as sleep } from 'node:timers/promises';

const clients = [];
const id = crypto.randomUUID().slice(0, 8);
const origin = 'http://127.0.0.1:3000';
async function api(user, path, method = 'GET', body, expected) {
  const res = await fetch(origin + '/api' + path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(user && { Authorization: 'Bearer ' + user.accessToken }),
    },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(12000),
  });
  const result = await res.text();
  if (expected ? res.status !== expected : !res.ok)
    throw Error(method + ' ' + path.split('/')[1] + ' ' + res.status + ' ' + result.slice(0, 180));
  return result && JSON.parse(result);
}
async function until(check, label, seconds = 12) {
  const end = Date.now() + seconds * 1000;
  do {
    const value = await check();
    if (value) return value;
    await sleep(80);
  } while (Date.now() < end);
  throw Error('Timed out waiting for ' + label);
}
async function join(user, doc, port) {
  const client = new Client({
    brokerURL: 'ws://127.0.0.1:' + port + '/ws?token=' + user.accessToken,
    reconnectDelay: 0,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
  });
  clients.push(client);
  const frames = [];
  const send = (action, payload = {}) =>
    client.publish({
      destination: '/app' + doc + '/' + action,
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(payload),
    });
  const wait = (type, predicate = () => true) =>
    until(
      () => {
        const n = frames.findIndex((f) => f.type === type && predicate(f));
        if (n >= 0) return frames.splice(n, 1)[0];
      },
      type + ' on ' + port,
    );
  client.onConnect = () => {
    for (const dest of [
      '/topic' + doc,
      ...['init', 'errors', 'ack', 'resync'].map((x) => '/user/queue/' + x),
    ])
      client.subscribe(dest, (m) => frames.push(JSON.parse(m.body)));
    send('join');
  };
  client.activate();
  const init = await wait('init');
  const edit = async (baseVersion, clientId, delta, operationId = crypto.randomUUID()) => {
    send('operation', { baseVersion, clientId, delta, operationId });
    return wait('ack', (a) => a.operationId === operationId);
  };
  return { init, wait, send, edit };
}
const register = (name) =>
  api(
    null,
    '/auth/register',
    'POST',
    {
      email: name + id + '@example.com',
      username: name + id,
      displayName: name,
      password: 'local-test-' + id,
    },
    201,
  );
const owner = await register('owner');
const editor = await register('editor');
const viewer = await register('viewer');
const login = await api(null, '/auth/login', 'POST', {
  identifier: owner.user.email,
  password: 'local-test-' + id,
});
const refresh = (token) => ({ refreshToken: token.refreshToken });
const rotated = await api(null, '/auth/refresh', 'POST', refresh(login));
assert.equal((await api(rotated, '/auth/me')).id, owner.user.id);
await api(null, '/auth/refresh', 'POST', refresh(login), 401);
await api(rotated, '/auth/logout', 'POST', refresh(rotated), 204);
await api(null, '/auth/refresh', 'POST', refresh(rotated), 401);
console.log('PASS registration, login, refresh rotation, logout');
const doc =
  '/documents/' +
  (await api(owner, '/documents', 'POST', { title: id, content: [{ insert: 'Test\n' }] }, 201)).id;
try {
  await api(owner, doc, 'PUT', { title: 'Smoke ' + id });
  assert.equal((await api(owner, '/documents?q=' + id)).length, 1);
  await api(owner, doc + '/share', 'POST', { email: editor.user.email, role: 'EDITOR' });
  const invite = await api(owner, doc + '/share', 'POST', { role: 'VIEWER' });
  const path = '/invites/' + invite.inviteToken;
  assert.equal((await api(viewer, path)).role, 'VIEWER');
  for (let i = 0; i < 2; i++) await api(viewer, path + '/accept', 'POST');
  assert.equal((await api(viewer, doc)).role, 'VIEWER');
  await api(viewer, doc, 'PUT', { content: [{ insert: 'no\n' }] }, 403);
  await api(editor, doc, 'DELETE', undefined, 403);
  console.log('PASS CRUD, search, sharing, invite acceptance, roles');
  const a = await join(owner, doc, 8081),
    b = await join(editor, doc, 8082),
    c = await join(viewer, doc, 3000);
  await a.wait('presence', (f) => f.users.some((u) => u.userId === editor.user.id));
  b.send('cursor', { index: 1, length: 2 });
  await a.wait('cursor', (f) => f.index === 1 && f.length === 2);
  c.send('operation', {
    operationId: crypto.randomUUID(),
    baseVersion: c.init.version,
    clientId: 'c',
    delta: [{ insert: 'no' }],
  });
  await c.wait('error', (f) => f.code === 'FORBIDDEN');
  a.send('operation', {
    operationId: crypto.randomUUID(),
    baseVersion: a.init.version + 50,
    clientId: 'a',
    delta: [{ insert: 'stale' }],
  });
  assert.equal((await a.wait('resync')).version, a.init.version);
  await a.wait('error', (f) => f.code === 'RESYNC_REQUIRED');
  console.log('PASS cross-node join, presence, cursor, viewer rejection, resync');
  const key = crypto.randomUUID(),
    start = a.init.version;
  const [x, y] = await Promise.all([
    a.edit(start, 'a', [{ insert: 'A' }], key),
    b.edit(start, 'z', [{ insert: 'B' }]),
  ]);
  assert.equal((await a.edit(start, 'a', [{ insert: 'A' }], key)).version, x.version);
  const version = Math.max(x.version, y.version);
  await c.wait('operation', (f) => f.version === version);
  assert.equal((await api(owner, doc)).content.map((o) => o.insert).join(''), 'ABTest\n');
  console.log('PASS concurrent inserts, idempotency and broadcast');
  await b.edit(version, 'z', [{ retain: 2, attributes: { color: 'red', bold: true } }]);
  await a.edit(version, 'a', [{ retain: 2, attributes: { color: 'blue' } }]);
  const styled = await api(owner, doc);
  assert.deepEqual(styled.content[0].attributes, { color: 'blue', bold: true });
  console.log('PASS server-order formatting');
  const cp = await api(editor, doc + '/versions', 'POST', { label: 'checkpoint' }, 201);
  for (let v = styled.version; v < 51; v++) {
    assert.equal((await a.edit(v, 'a', [{ insert: 'x' }])).version, v + 1);
    if (v % 10 === 0) for (const s of [a, b, c]) s.send('heartbeat');
  }
  assert.ok((await api(owner, doc + '/versions')).some((v) => v.version === 40));
  const report = await until(
    async () => {
      const r = await api(owner, doc + '/recovery');
      return r.snapshotVersion === 50 && r.source === 'KAFKA' && r;
    },
    'Kafka snapshot',
    40,
  );
  assert.ok(report.matchesCurrent);
  console.log('PASS checkpoint cadence, v50 snapshot and replay', report.source);
  const restored = await api(owner, doc + '/versions/' + cp.id + '/restore', 'POST');
  assert.deepEqual(restored.content, styled.content);
  await b.wait('operation', (f) => f.version === restored.version);
  assert.ok((await api(owner, doc + '/recovery', 'POST')).matchesCurrent);
  const rejoined = await join(editor, doc, 8083);
  assert.deepEqual(rejoined.init.content, restored.content);
  rejoined.send('leave');
  await api(owner, doc + '/collaborators/' + viewer.user.id, 'DELETE', undefined, 204);
  assert.ok(!(await api(owner, doc + '/collaborators')).some((u) => u.userId === viewer.user.id));
  await api(owner, doc, 'DELETE', undefined, 204);
  await Promise.all([a.wait('document-deleted'), b.wait('document-deleted')]);
  console.log('PASS live restore, recovery, collaborator removal, deletion');
} finally {
  await Promise.all(clients.map((c) => c.deactivate({ force: true })));
}
