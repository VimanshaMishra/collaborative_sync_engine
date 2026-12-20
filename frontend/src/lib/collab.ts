import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs';
import type Quill from 'quill';
import type {
  AckMessage,
  CursorBroadcast,
  Delta,
  DocumentDeletedMessage,
  ErrorMessage,
  InitMessage,
  OperationBroadcast,
  PresenceMessage,
  PresenceUser,
  ResyncMessage,
} from './types';
import {
  applyChange,
  diffDocs,
  docLength,
  isNoOp,
  transform,
  trimTrailingRetain,
} from './ot';

export type ConnectionStatus =
  | 'connecting'
  | 'connected'
  | 'reconnecting'
  | 'disconnected'
  | 'error';

export interface CollabCallbacks {
  onStatus: (status: ConnectionStatus) => void;
  onInit: (message: InitMessage) => void;
  onPresence: (users: PresenceUser[]) => void;
  onCursor: (cursor: CursorBroadcast) => void;
  onError: (error: ErrorMessage) => void;
  onDocumentDeleted: () => void;
  onRemoteChange?: () => void;
  onVersion?: (version: number) => void;
}

interface InFlightOperation {
  operationId: string;
  delta: Delta;
}

interface CollabOptions {
  documentId: string;
  token: string;
  reconnectToken?: () => Promise<string | null>;
  clientId: string;
  getQuill: () => Quill | null;
  callbacks: CollabCallbacks;
}

const LOCAL_DEBOUNCE_MS = 140;
const CURSOR_THROTTLE_MS = 110;
const HEARTBEAT_MS = 10_000;

/**
 * One browser's realtime session for one document.
 *
 * The client keeps at most one unacknowledged operation in flight. While it is
 * in flight, remote operations are transformed against it and applied to the
 * local editor; the in-flight delta is rebased forward at the same time. When
 * the ack arrives the server state catches up and any edits made during the
 * round trip are sent as the next operation. Serializing local operations keeps
 * the server's "transform against everything since baseVersion" rule correct
 * without needing per-client server state.
 */
export class CollaborativeSession {
  private readonly documentId: string;
  private readonly token: string;
  private readonly reconnectToken?: CollabOptions['reconnectToken'];
  private readonly clientId: string;
  private readonly getQuill: () => Quill | null;
  private readonly callbacks: CollabCallbacks;

  private client: Client | null = null;
  private subscriptions: StompSubscription[] = [];
  private serverDoc: Delta = [{ insert: '\n' }];
  private serverVersion = 0;
  private inflight: InFlightOperation | null = null;
  private joined = false;
  private dirty = false;
  private disposed = false;

  private localTimer: ReturnType<typeof setTimeout> | null = null;
  private cursorTimer: ReturnType<typeof setTimeout> | null = null;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private lastResyncAt = 0;
  private lastCursor: { index: number; length: number } | null = null;

  constructor(options: CollabOptions) {
    this.documentId = options.documentId;
    this.token = options.token;
    this.reconnectToken = options.reconnectToken;
    this.clientId = options.clientId;
    this.getQuill = options.getQuill;
    this.callbacks = options.callbacks;
  }

  connect(): void {
    if (this.client) {
      return;
    }
    const client = new Client({
      brokerURL: this.brokerUrl(this.token),
      connectHeaders: { Authorization: `Bearer ${this.token}` },
      reconnectDelay: 2_000,
      connectionTimeout: 10_000,
      heartbeatIncoming: HEARTBEAT_MS,
      heartbeatOutgoing: HEARTBEAT_MS,
      debug: () => undefined,
    });

    let firstAttempt = true;
    client.beforeConnect = async () => {
      if (!firstAttempt && this.reconnectToken) {
        // An expired handshake cannot trigger the REST refresh interceptor.
        const token = await this.reconnectToken().catch(() => null);
        if (token) {
          client.brokerURL = this.brokerUrl(token);
          client.connectHeaders = { Authorization: `Bearer ${token}` };
        }
      }
      firstAttempt = false;
    };
    client.onConnect = () => {
      this.joined = false;
      this.inflight = null;
      this.subscribe();
      this.sendJoin();
      this.startHeartbeat();
    };
    client.onWebSocketClose = () => {
      this.stopHeartbeat();
      this.subscriptions = [];
      this.joined = false;
      this.inflight = null;
      this.callbacks.onStatus(this.disposed ? 'disconnected' : 'reconnecting');
    };
    client.onStompError = (frame) => {
      this.callbacks.onError({
        type: 'error',
        code: 'STOMP_ERROR',
        message: frame.headers.message ?? 'The realtime connection reported an error',
        currentVersion: null,
      });
    };
    client.onWebSocketError = () => {
      this.callbacks.onStatus('reconnecting');
    };

    this.client = client;
    this.callbacks.onStatus('connecting');
    client.activate();
  }

  disconnect(): void {
    this.disposed = true;
    this.clearTimers();
    if (this.client?.connected) {
      try {
        this.client.publish({
          destination: `/app/documents/${this.documentId}/leave`,
          body: '{}',
        });
      } catch {
        // The socket may already be closing.
      }
    }
    this.subscriptions.forEach((subscription) => {
      try {
        subscription.unsubscribe();
      } catch {
        // Already unsubscribed by the broker.
      }
    });
    this.subscriptions = [];
    void this.client?.deactivate();
    this.client = null;
    this.callbacks.onStatus('disconnected');
  }

  /** Called by the editor for every user-originated text change. */
  onLocalChange(): void {
    if (!this.joined) return;
    this.dirty = true;
    if (this.inflight) return;
    if (this.localTimer) {
      clearTimeout(this.localTimer);
    }
    this.localTimer = setTimeout(() => {
      this.localTimer = null;
      this.flushLocalChanges();
    }, LOCAL_DEBOUNCE_MS);
  }

  /** Called by the editor on selection change. */
  sendCursor(index: number, length: number): void {
    if (!this.joined) {
      return;
    }
    this.lastCursor = { index, length };
    if (this.cursorTimer) {
      return;
    }
    this.cursorTimer = setTimeout(() => {
      this.cursorTimer = null;
      const cursor = this.lastCursor;
      if (!cursor || !this.client?.connected) {
        return;
      }
      try {
        this.client.publish({
          destination: `/app/documents/${this.documentId}/cursor`,
          body: JSON.stringify(cursor),
        });
      } catch {
        // Cursors are ephemeral; dropping one is harmless.
      }
    }, CURSOR_THROTTLE_MS);
  }

  requestResync(): void {
    const now = Date.now();
    if (now - this.lastResyncAt < 1_000) {
      return;
    }
    this.lastResyncAt = now;
    this.joined = false;
    this.callbacks.onStatus('connecting');
    this.inflight = null;
    this.callbacks.onError({
      type: 'error',
      code: 'RESYNC',
      message: 'Catching up with the server',
      currentVersion: null,
    });
    if (this.client?.connected) {
      this.sendJoin();
    }
  }

  getClientId(): string {
    return this.clientId;
  }

  getVersion(): number {
    return this.serverVersion;
  }

  /* ------------------------------ internals ------------------------------ */

  private subscribe(): void {
    if (!this.client) {
      return;
    }
    const client = this.client;
    const documentTopic = `/topic/documents/${this.documentId}`;
    this.subscriptions.push(
      client.subscribe('/user/queue/init', (message) => this.onInitFrame(message)),
      client.subscribe('/user/queue/ack', (message) => this.onAckFrame(message)),
      client.subscribe('/user/queue/errors', (message) => this.onErrorFrame(message)),
      client.subscribe('/user/queue/resync', (message) => this.onResyncFrame(message)),
      client.subscribe(documentTopic, (message) => this.onTopicFrame(message)),
    );
  }

  private sendJoin(): void {
    this.client?.publish({
      destination: `/app/documents/${this.documentId}/join`,
      body: '{}',
    });
  }

  private onTopicFrame(message: IMessage): void {
    const payload = parse(message.body);
    if (!payload) {
      return;
    }
    const type = (payload as { type?: string }).type;
    if (type === 'operation') {
      this.onOperation(payload as OperationBroadcast);
    } else if (type === 'presence') {
      const presence = payload as PresenceMessage;
      this.callbacks.onPresence(presence.users ?? []);
    } else if (type === 'cursor') {
      this.callbacks.onCursor(payload as CursorBroadcast);
    } else if (type === 'document-deleted') {
      const deleted = payload as DocumentDeletedMessage;
      if (deleted.documentId === this.documentId) {
        this.callbacks.onDocumentDeleted();
      }
    }
  }

  private onInitFrame(message: IMessage): void {
    const init = parse<InitMessage>(message.body);
    if (!init || init.documentId !== this.documentId) {
      return;
    }
    this.dirty = false;
    this.serverDoc = normalizeDocument(init.content);
    this.serverVersion = init.version;
    this.inflight = null;
    this.joined = true;
    this.callbacks.onStatus('connected');

    const quill = this.getQuill();
    if (quill) {
      const selection = quill.getSelection();
      quill.setContents(this.serverDoc as never, 'api');
      if (selection) {
        const max = Math.max(0, quill.getLength() - 1);
        quill.setSelection(Math.min(selection.index, max), 0, 'silent');
      }
    }
    this.callbacks.onInit(init);
    this.callbacks.onPresence(init.users ?? []);
    this.callbacks.onVersion?.(this.serverVersion);
  }

  private onAckFrame(message: IMessage): void {
    const ack = parse<AckMessage>(message.body);
    if (!ack) {
      return;
    }
    this.completeOperation(ack.operationId, ack.version, ack.delta);
  }

  private onErrorFrame(message: IMessage): void {
    const error = parse<ErrorMessage>(message.body);
    if (error) {
      this.callbacks.onError(error);
      if (this.inflight && error.code !== 'RESYNC_REQUIRED') this.requestResync();
    }
  }

  private onResyncFrame(message: IMessage): void {
    const resync = parse<ResyncMessage>(message.body);
    if (!resync || resync.documentId !== this.documentId) {
      return;
    }
    this.dirty = false;
    this.serverDoc = normalizeDocument(resync.content);
    this.serverVersion = resync.version;
    this.inflight = null;
    this.callbacks.onVersion?.(this.serverVersion);
    const quill = this.getQuill();
    if (quill) {
      const selection = quill.getSelection();
      quill.setContents(this.serverDoc as never, 'api');
      if (selection) {
        const max = Math.max(0, quill.getLength() - 1);
        quill.setSelection(Math.min(selection.index, max), 0, 'silent');
      }
    }
  }

  private onOperation(event: OperationBroadcast): void {
    if (!this.joined || event.documentId !== this.documentId || event.version <= this.serverVersion) {
      return;
    }

    if (this.inflight && event.operationId === this.inflight.operationId) {
      this.completeOperation(event.operationId, event.version, event.delta);
      return;
    }

    if (event.clientId === this.clientId) {
      // Our own operation echoed back after the ack (or after a reconnect).
      if (event.version > this.serverVersion) {
        this.requestResync();
      }
      return;
    }

    if (event.version !== this.serverVersion + 1) {
      this.requestResync();
      return;
    }

    if (this.inflight && event.baseVersion > this.serverVersion) {
      // The remote operation was created on a state that already contains an
      // operation we have not observed. Transforming would double-apply it.
      this.requestResync();
      return;
    }

    try {
      // Rebase the incoming edit through BOTH layers of local changes:
      // the sent operation and any typing still buffered by the editor.
      let remote = event.delta;
      let expected = this.serverDoc;
      if (this.inflight) {
        expected = applyChange(this.serverDoc, this.inflight.delta);
        const pair = transform(remote, this.inflight.delta, event.clientId,
          this.clientId, docLength(this.serverDoc));
        this.inflight.delta = pair.bPrime;
        remote = pair.aPrime;
      }
      const quill = this.getQuill();
      if (quill && this.dirty) {
        const buffered = diffDocs(expected, normalizeDocument(quill.getContents().ops as Delta));
        if (!isNoOp(buffered)) {
          remote = transform(remote, buffered, event.clientId, this.clientId,
            docLength(expected)).aPrime;
        }
      }
      this.applyToEditor(remote);
    } catch {
      this.requestResync();
      return;
    }

    this.serverDoc = applyChange(this.serverDoc, event.delta);
    this.serverVersion = event.version;
    this.callbacks.onRemoteChange?.();
    this.callbacks.onVersion?.(this.serverVersion);
  }

  private completeOperation(operationId: string, version: number, delta: Delta): void {
    if (!this.inflight || this.inflight.operationId !== operationId) {
      return;
    }
    if (version !== this.serverVersion + 1) {
      this.requestResync();
      return;
    }
    this.serverDoc = applyChange(this.serverDoc, delta);
    this.serverVersion = version;
    this.inflight = null;
    this.callbacks.onVersion?.(this.serverVersion);
    // Edits made while the operation was in flight are now diffed against the
    // acknowledged server state and sent as the next operation.
    this.flushLocalChanges();
  }

  private flushLocalChanges(): void {
    if (!this.dirty || !this.joined || this.inflight || !this.client?.connected) {
      return;
    }
    const quill = this.getQuill();
    if (!quill) {
      return;
    }
    this.dirty = false;
    const current = quill.getContents().ops as Delta;
    let change: Delta;
    try {
      change = diffDocs(this.serverDoc, normalizeDocument(current));
    } catch {
      this.requestResync();
      return;
    }
    const delta = trimTrailingRetain(change);
    if (delta.length === 0 || isNoOp(delta)) {
      return;
    }
    const operationId = crypto.randomUUID();
    this.inflight = { operationId, delta };
    try {
      this.client.publish({
        destination: `/app/documents/${this.documentId}/operation`,
        body: JSON.stringify({
          operationId,
          clientId: this.clientId,
          baseVersion: this.serverVersion,
          delta,
        }),
      });
    } catch {
      this.inflight = null;
      this.requestResync();
    }
  }

  private applyToEditor(delta: Delta): void {
    const quill = this.getQuill();
    if (!quill) {
      return;
    }
    const trimmed = trimTrailingRetain(delta);
    if (trimmed.length === 0) {
      return;
    }
    quill.updateContents(trimmed as never, 'api');
  }

  private startHeartbeat(): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      if (!this.joined || !this.client?.connected) {
        return;
      }
      try {
        this.client.publish({
          destination: `/app/documents/${this.documentId}/heartbeat`,
          body: '{}',
        });
      } catch {
        // The reconnect handler will rejoin.
      }
    }, HEARTBEAT_MS);
  }

  private stopHeartbeat(): void {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }

  private clearTimers(): void {
    this.stopHeartbeat();
    if (this.localTimer) {
      clearTimeout(this.localTimer);
      this.localTimer = null;
    }
    if (this.cursorTimer) {
      clearTimeout(this.cursorTimer);
      this.cursorTimer = null;
    }
  }

  private brokerUrl(token: string): string {
    const explicit = import.meta.env.VITE_WS_URL as string | undefined;
    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const base = explicit ?? `${protocol}//${window.location.host}/ws`;
    const separator = base.includes('?') ? '&' : '?';
    return `${base}${separator}token=${encodeURIComponent(token)}`;
  }
}

function parse<T>(body: string): T | null {
  try {
    return JSON.parse(body) as T;
  } catch {
    return null;
  }
}

function normalizeDocument(delta: Delta | null | undefined): Delta {
  if (!delta || delta.length === 0) {
    return [{ insert: '\n' }];
  }
  const text = delta
    .filter((op): op is { insert: string; attributes?: Record<string, unknown> } => 'insert' in op)
    .map((op) => op.insert)
    .join('');
  if (text.endsWith('\n')) {
    return delta;
  }
  return [...delta, { insert: '\n' }];
}
