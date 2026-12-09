-- Collab Sync Engine initial schema.
-- Content columns store Quill Delta JSON. Timestamps are timezone-aware.

CREATE TABLE users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    username      VARCHAR(50)  NOT NULL UNIQUE,
    display_name  VARCHAR(100) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    avatar_color  VARCHAR(20)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE documents (
    id             UUID PRIMARY KEY,
    title          VARCHAR(255) NOT NULL,
    content        TEXT         NOT NULL,
    version        BIGINT       NOT NULL DEFAULT 1,
    owner_id       UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    last_edited_by UUID REFERENCES users (id) ON DELETE SET NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    entity_version BIGINT       NOT NULL DEFAULT 0
);
CREATE INDEX idx_documents_owner ON documents (owner_id);
CREATE INDEX idx_documents_updated ON documents (updated_at DESC);

CREATE TABLE document_permissions (
    id               UUID PRIMARY KEY,
    document_id      UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    user_id          UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role             VARCHAR(20) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_accessed_at TIMESTAMPTZ,
    CONSTRAINT uk_permission_document_user UNIQUE (document_id, user_id)
);
CREATE INDEX idx_permissions_user_accessed ON document_permissions (user_id, last_accessed_at DESC);
CREATE INDEX idx_permissions_document ON document_permissions (document_id);

CREATE TABLE document_invites (
    id          UUID PRIMARY KEY,
    document_id UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    token       VARCHAR(64) NOT NULL UNIQUE,
    role        VARCHAR(20) NOT NULL,
    created_by  UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_invites_document ON document_invites (document_id);
CREATE INDEX idx_invites_token ON document_invites (token);

CREATE TABLE document_operations (
    id               UUID PRIMARY KEY,
    document_id      UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    version          BIGINT      NOT NULL,
    base_version     BIGINT      NOT NULL,
    operation_id     UUID        NOT NULL,
    client_id        VARCHAR(100) NOT NULL,
    user_id          UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    operation_json   TEXT        NOT NULL,
    transformed_json TEXT        NOT NULL,
    base_length      INTEGER     NOT NULL,
    result_length    INTEGER     NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_operation_id UNIQUE (operation_id),
    CONSTRAINT uk_document_version UNIQUE (document_id, version)
);
CREATE INDEX idx_operations_document_version ON document_operations (document_id, version);

CREATE TABLE document_snapshots (
    id          UUID PRIMARY KEY,
    document_id UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    version     BIGINT      NOT NULL,
    content     TEXT        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_snapshot_document_version UNIQUE (document_id, version)
);
CREATE INDEX idx_snapshots_document_version ON document_snapshots (document_id, version DESC);

CREATE TABLE document_versions (
    id          UUID PRIMARY KEY,
    document_id UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    version     BIGINT      NOT NULL,
    content     TEXT        NOT NULL,
    label       VARCHAR(255),
    created_by  UUID REFERENCES users (id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_versions_document_version ON document_versions (document_id, version DESC);
CREATE INDEX idx_versions_document_created ON document_versions (document_id, created_at DESC);

CREATE TABLE refresh_tokens (
    id         UUID PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked    BOOLEAN     NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_refresh_tokens_hash ON refresh_tokens (token_hash);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    aggregate_id    UUID         NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    partition_key   VARCHAR(100) NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_error      TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at         TIMESTAMPTZ
);
CREATE INDEX idx_outbox_status_next ON outbox_events (status, next_attempt_at, created_at);
