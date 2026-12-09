export type PermissionRole = 'OWNER' | 'EDITOR' | 'VIEWER';

export interface User {
  id: string;
  email: string;
  username: string;
  displayName: string;
  avatarColor: string;
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  expiresInSeconds: number;
  user: User;
}

export interface LoginRequest {
  identifier: string;
  password: string;
}

export interface RegisterRequest {
  email: string;
  username: string;
  displayName: string;
  password: string;
}

export interface DocumentSummary {
  id: string;
  title: string;
  version: number;
  role: PermissionRole;
  owner: User;
  createdAt: string;
  updatedAt: string;
  lastAccessedAt: string | null;
  shared: boolean;
}

export interface Collaborator {
  userId: string;
  email: string;
  username: string;
  displayName: string;
  avatarColor: string;
  role: PermissionRole;
  lastAccessedAt: string | null;
}

export interface DocumentResponse {
  id: string;
  title: string;
  version: number;
  role: PermissionRole;
  owner: User;
  lastEditedBy: User | null;
  content: Delta;
  createdAt: string;
  updatedAt: string;
  collaborators: Collaborator[];
}

export interface ShareResponse {
  type: 'collaborator' | 'invite';
  collaborator: Collaborator | null;
  inviteToken: string | null;
  inviteUrl: string | null;
  expiresAt: string | null;
}

export interface InvitePreview {
  documentId: string;
  title: string;
  role: PermissionRole;
  expiresAt: string;
  alreadyCollaborator: boolean;
}

export interface InviteAcceptResponse {
  documentId: string;
  title: string;
  role: PermissionRole;
}

export interface VersionSummary {
  id: string;
  version: number;
  label: string | null;
  createdBy: User | null;
  createdAt: string;
}

export interface VersionDetail {
  id: string;
  version: number;
  label: string | null;
  content: Delta;
  createdAt: string;
}

export interface RecoveryReport {
  documentId: string;
  title: string;
  currentVersion: number;
  snapshotVersion: number;
  recoveredVersion: number;
  source: string;
  eventsReplayed: number;
  matchesCurrent: boolean;
  repaired: boolean;
  newVersion: number;
  message: string;
}

export interface ApiErrorBody {
  timestamp: string;
  status: number;
  code: string;
  message: string;
  path: string;
  fields?: Record<string, string>;
}

/* ---------- Quill Delta wire types (must match the backend OT model) ---------- */

export type Attributes = Record<string, unknown>;

export type DeltaOp =
  | { insert: string; attributes?: Attributes }
  | { retain: number; attributes?: Attributes }
  | { delete: number };

export type Delta = DeltaOp[];

/* ---------- WebSocket frames ---------- */

export interface PresenceUser {
  userId: string;
  displayName: string;
  avatarColor: string;
  sessionId: string;
  joinedAt: string;
}

export interface InitMessage {
  type: 'init';
  documentId: string;
  version: number;
  content: Delta;
  users: PresenceUser[];
  sessionId: string;
}

export interface OperationBroadcast {
  type: 'operation';
  documentId: string;
  version: number;
  operationId: string;
  clientId: string;
  userId: string;
  baseVersion: number;
  delta: Delta;
  timestamp: string;
}

export interface AckMessage {
  type: 'ack';
  operationId: string;
  version: number;
  delta: Delta;
}

export interface PresenceMessage {
  type: 'presence';
  documentId: string;
  users: PresenceUser[];
  originNode: string;
}

export interface CursorBroadcast {
  type: 'cursor';
  documentId: string;
  userId: string;
  displayName: string;
  avatarColor: string;
  sessionId: string;
  index: number;
  length: number;
  originNode: string;
}

export interface ErrorMessage {
  type: 'error';
  code: string;
  message: string;
  currentVersion: number | null;
}

export interface ResyncMessage {
  type: 'resync';
  documentId: string;
  version: number;
  content: Delta;
}

export interface DocumentDeletedMessage {
  type: 'document-deleted';
  documentId: string;
}

export interface SystemInfo {
  nodeId: string;
  liveNodes: string[];
  configuredNodes: string[];
  routingEnabled: boolean;
  kafkaEnabled: boolean;
  snapshotInterval: number;
  versionInterval: number;
  presenceTtlSeconds: number;
}

export interface CursorState {
  userId: string;
  displayName: string;
  avatarColor: string;
  sessionId: string;
  index: number;
  length: number;
  updatedAt: number;
}
