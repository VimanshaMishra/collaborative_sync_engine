import { afterEach, expect, it, vi } from 'vitest';
import type Quill from 'quill';
import { CollaborativeSession } from './collab';
import { applyChange, docText } from './ot';
import type { Delta } from './types';
import { TEMPLATES } from './templates';

const transport = vi.hoisted(() => ({
  frames: new Map<string, (frame: { body: string }) => void>(),
  publish: vi.fn(),
}));
vi.mock('@stomp/stompjs', () => ({
  Client: class {
    connected = true;
    publish = transport.publish;
    onConnect = () => {};
    activate() {
      this.onConnect();
    }
    subscribe(dest: string, receive: (frame: { body: string }) => void) {
      transport.frames.set(dest, receive);
      return { unsubscribe() {} };
    }
    deactivate() {}
  },
}));
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  transport.publish.mockClear();
  transport.frames.clear();
});

it.each([false, true])('rebases buffered typing when an earlier edit is in flight: %s', (sent) => {
  vi.useFakeTimers();
  vi.stubGlobal('window', { location: { protocol: 'http:', host: 'localhost' } });
  let contents: Delta = [];
  const quill = {
    getSelection: () => null,
    getContents: () => ({ ops: contents }),
    setContents: (ops: Delta) => {
      contents = ops;
    },
    updateContents: (ops: Delta) => {
      contents = applyChange(contents, ops);
    },
  };
  const session = new CollaborativeSession({
    documentId: 'doc',
    clientId: 'a',
    token: 'test',
    getQuill: () => quill as unknown as Quill,
    callbacks: {
      onInit: vi.fn(),
      onStatus: vi.fn(),
      onError: vi.fn(),
      onCursor: vi.fn(),
      onPresence: vi.fn(),
      onDocumentDeleted: vi.fn(),
    },
  });
  const frame = (dest: string, data: object) =>
    transport.frames.get(dest)!({ body: JSON.stringify({ documentId: 'doc', ...data }) });
  session.connect();
  frame('/user/queue/init', { version: 1, content: [{ insert: 'abc\n' }] });
  if (sent) {
    contents = [{ insert: 'Xabc\n' }];
    session.onLocalChange();
    vi.advanceTimersByTime(150);
  }
  contents = [{ insert: 'XYabc\n' }];
  session.onLocalChange();
  const remote = {
    type: 'operation',
    operationId: 'r',
    clientId: 'b',
    version: 2,
    baseVersion: 1,
    delta: [{ retain: 1 }, { delete: 1 }],
  };
  frame('/topic/documents/doc', remote);
  frame('/topic/documents/doc', remote);
  expect(docText(contents)).toBe('XYac\n');
  if (sent) {
    const op = JSON.parse(transport.publish.mock.calls.at(-1)![0].body);
    frame('/user/queue/ack', { version: 3, operationId: op.operationId, delta: [{ insert: 'X' }] });
  }
  vi.advanceTimersByTime(150);
  const pending = JSON.parse(transport.publish.mock.calls.at(-1)![0].body);
  expect(pending.baseVersion).toBe(sent ? 3 : 2);
  expect(pending.delta).toEqual(sent ? [{ retain: 1 }, { insert: 'Y' }] : [{ insert: 'XY' }]);
  // A non-user DOM adjustment while waiting for an ack must not start a save loop.
  const sends = transport.publish.mock.calls.length;
  contents = [{ insert: 'XYac\n\n' }];
  frame('/user/queue/ack', {
    version: pending.baseVersion + 1,
    operationId: pending.operationId,
    delta: pending.delta,
  });
  vi.advanceTimersByTime(500);
  expect(transport.publish.mock.calls.length).toBe(sends);
  session.disconnect();
});

it('stores Quill block styles only on line endings', () => {
  for (const template of TEMPLATES) {
    for (const op of template.content) {
      if ('insert' in op && op.attributes?.header) expect(op.insert).toBe('\n');
    }
  }
});
