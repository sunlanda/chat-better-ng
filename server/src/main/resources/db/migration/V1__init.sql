-- chat-better-ng schema (PostgreSQL 16 + pgvector)
-- Tenant isolation is enforced in the application by Hibernate's @TenantId
-- discriminator plus explicit tenant_id predicates for native SQL.

CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE tenants (
    id               uuid PRIMARY KEY,
    slug             varchar(64)  NOT NULL UNIQUE,
    name             varchar(160) NOT NULL,
    public_key       varchar(80)  NOT NULL UNIQUE,
    allowed_origins  text         NOT NULL DEFAULT '[]',
    widget_title     varchar(120) NOT NULL DEFAULT 'AI Assistant',
    welcome_message  varchar(1000) NOT NULL DEFAULT '你好！有什么可以帮你？',
    primary_color    varchar(9)   NOT NULL DEFAULT '#4f46e5',
    widget_position  varchar(24)  NOT NULL DEFAULT 'BOTTOM_RIGHT',
    locale           varchar(16)  NOT NULL DEFAULT 'zh-CN',
    enabled          boolean      NOT NULL DEFAULT true,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL
);

CREATE TABLE users (
    id            uuid PRIMARY KEY,
    tenant_id     uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    email         varchar(255) NOT NULL,
    password_hash varchar(100) NOT NULL,
    display_name  varchar(120) NOT NULL,
    role          varchar(24)  NOT NULL DEFAULT 'OWNER',
    enabled       boolean      NOT NULL DEFAULT true,
    last_login_at timestamptz,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL
);
CREATE UNIQUE INDEX uq_users_tenant_email ON users (tenant_id, lower(email));
CREATE INDEX idx_users_tenant ON users (tenant_id);

CREATE TABLE knowledge_documents (
    id            uuid PRIMARY KEY,
    tenant_id     uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    file_name     varchar(255) NOT NULL,
    content_type  varchar(120) NOT NULL,
    size_bytes    bigint       NOT NULL,
    object_key    varchar(512) NOT NULL,
    status        varchar(24)  NOT NULL,
    title         varchar(255),
    category      varchar(120),
    summary       text,
    chapter_count integer      NOT NULL DEFAULT 0,
    chunk_count   integer      NOT NULL DEFAULT 0,
    error_message text,
    uploaded_by   uuid,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    learned_at    timestamptz
);
CREATE INDEX idx_documents_tenant_created ON knowledge_documents (tenant_id, created_at DESC);
CREATE INDEX idx_documents_tenant_status ON knowledge_documents (tenant_id, status);
CREATE INDEX idx_documents_tenant_name ON knowledge_documents (tenant_id, lower(file_name));

CREATE TABLE document_chapters (
    id          uuid PRIMARY KEY,
    tenant_id   uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    document_id uuid         NOT NULL REFERENCES knowledge_documents (id) ON DELETE CASCADE,
    ordinal     integer      NOT NULL,
    title       varchar(255) NOT NULL,
    summary     text,
    created_at  timestamptz  NOT NULL,
    CONSTRAINT uq_chapters_document_ordinal UNIQUE (document_id, ordinal)
);
CREATE INDEX idx_chapters_tenant_document ON document_chapters (tenant_id, document_id);

CREATE TABLE knowledge_chunks (
    id          uuid PRIMARY KEY,
    tenant_id   uuid         NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    document_id uuid         NOT NULL REFERENCES knowledge_documents (id) ON DELETE CASCADE,
    chapter_id  uuid REFERENCES document_chapters (id) ON DELETE CASCADE,
    ordinal     integer      NOT NULL,
    content     text         NOT NULL,
    page_number integer,
    char_count  integer      NOT NULL,
    embedding   vector(1024),
    created_at  timestamptz  NOT NULL,
    CONSTRAINT uq_chunks_document_ordinal UNIQUE (document_id, ordinal)
);
CREATE INDEX idx_chunks_tenant_document ON knowledge_chunks (tenant_id, document_id);
CREATE INDEX idx_chunks_embedding_hnsw ON knowledge_chunks USING hnsw (embedding vector_cosine_ops);
CREATE INDEX idx_chunks_content_trgm ON knowledge_chunks USING gin (content gin_trgm_ops);

CREATE TABLE ingestion_jobs (
    id            uuid PRIMARY KEY,
    tenant_id     uuid        NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    status        varchar(24) NOT NULL,
    total         integer     NOT NULL,
    document_ids  text        NOT NULL DEFAULT '[]',
    processed     integer     NOT NULL DEFAULT 0,
    failed        integer     NOT NULL DEFAULT 0,
    error_message text,
    created_by    uuid,
    created_at    timestamptz NOT NULL,
    started_at    timestamptz,
    completed_at  timestamptz
);
CREATE INDEX idx_jobs_tenant_created ON ingestion_jobs (tenant_id, created_at DESC);

CREATE TABLE chat_sessions (
    id              uuid PRIMARY KEY,
    tenant_id       uuid        NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    visitor_id      varchar(80) NOT NULL,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    last_message_at timestamptz
);
CREATE INDEX idx_sessions_tenant_visitor ON chat_sessions (tenant_id, visitor_id);

CREATE TABLE chat_messages (
    id           uuid PRIMARY KEY,
    tenant_id    uuid        NOT NULL REFERENCES tenants (id) ON DELETE CASCADE,
    session_id   uuid        NOT NULL REFERENCES chat_sessions (id) ON DELETE CASCADE,
    role         varchar(16) NOT NULL,
    content      text        NOT NULL,
    sources_json text,
    latency_ms   integer,
    created_at   timestamptz NOT NULL
);
CREATE INDEX idx_messages_tenant_session_created ON chat_messages (tenant_id, session_id, created_at);
