# Architecture

## 1. Goals and scope

ChatBetter is a **private-deployable, multi-tenant RAG customer-service reference implementation**. It optimizes for:

- One Java process + one PostgreSQL + one MinIO + one Ollama for a self-hosted deployment.
- A clear security boundary between tenants.
- Graceful degradation when the local model is unavailable.
- A widget integration that requires only a `<script>` tag.

Non-goals in this version: OCR for scanned PDFs, human handoff/ticketing, billing, SSO, distributed task queues, and a full platform-admin UI.

## 2. Runtime components

| Component | Technology | Responsibility |
| --- | --- | --- |
| Admin SPA | AngularJS 1.8 + ngRoute | Upload, learn, inspect, test, configure widget |
| Embed widget | Dependency-free JS + Shadow DOM | Public chat UI, SSE client, local session persistence |
| API | Spring Boot 3.3 / Spring MVC | Auth, tenant resolution, documents, jobs, chat |
| RAG pipeline | PDFBox / Apache POI, custom chunker, Ollama client | Extract, classify, summarize, chunk, embed, retrieve, generate |
| Vector / relational DB | PostgreSQL 16 + pgvector + pg_trgm | System of record + vector and lexical indexes |
| Object storage | MinIO (S3-compatible) | Original uploaded documents |
| Model server | Ollama (OpenAI-compatible `/v1`) | Chat completion + embeddings |
| Reverse proxy (recommended) | Nginx / Caddy | TLS, buffering off for SSE, upload limits |

### Deployment topology

```text
Internet
  │
  ├── /admin/*, /api/v1/*, /embed/*  ──►  Spring Boot :8080
  │                                          ├── PostgreSQL :5432
  │                                          ├── MinIO :9000 (private)
  │                                          └── Ollama :11434 (private)
  │
  └── customer websites ──► /api/v1/public/embed/{publicKey}/*
```

Only port 8080 (behind TLS) should be public. MinIO, Ollama and PostgreSQL should stay on the internal Docker network.

## 3. Code map

```text
com.chatbetter
├── auth/            JWT, login, password, AuthPrincipal
├── chat/            sessions, retrieval, prompt, SSE, non-stream chat
├── common/          problem+json, trace id, rate limiter, converters
├── config/          properties, security, Hibernate tenant resolver, seeding
├── knowledge/       documents, chapters, jobs, upload/delete, DTOs
│   └── ingest/      extractor, chapter splitter, chunker, enrichment, job pipeline
├── platform/        optional bootstrap tenant provisioning
├── security/        public CORS + public tenant/rate-limit filters
├── storage/         ObjectStorage, MinIO and local implementations
├── tenant/          Tenant, context, settings, public config
├── user/            User + role
└── ai/              OpenAI-compatible client, embedding service, prompts helpers
```

## 4. Data model

All tenant-scoped tables include `tenant_id` and composite indexes. Foreign keys cascade on tenant deletion.

| Table | Purpose | Tenant-scoped |
| --- | --- | --- |
| `tenants` | Tenant, public key, widget config, allowed origins | no |
| `users` | Admin accounts | yes (`@TenantId`) |
| `knowledge_documents` | Uploaded file metadata, status, summary, classification | yes |
| `document_chapters` | Detected chapters and LLM/heuristic summaries | yes |
| `knowledge_chunks` | Text chunks, optional `vector(1024)`, page number | yes |
| `ingestion_jobs` | Async batch jobs, progress, document id list | yes |
| `chat_sessions` | Public visitor sessions | yes |
| `chat_messages` | User/assistant messages, sources JSON, latency | yes |

Important columns:

- `knowledge_chunks.embedding vector(1024)` with HNSW cosine index.
- `knowledge_chunks.content` with GIN `pg_trgm` index.
- `ingestion_jobs.document_ids` is JSON text serialized by `UuidListConverter`; no separate job-item table in v1.
- Timestamps are `timestamptz`; Java uses `Instant` and UTC.

The JPA entities deliberately **do not map** the `embedding` column. Vectors are written with `JdbcTemplate` (`CAST(? AS vector)`) so the SQL and dimension are explicit and Hibernate schema validation stays simple.

## 5. Authentication and tenant resolution

### Admin request

1. `JwtAuthenticationFilter` parses `Authorization: Bearer`.
2. It sets Spring Security context and `TenantContext`.
3. Hibernate resolves the current tenant through `TenantIdentifierResolver`.
4. Repositories annotated with `@TenantId` automatically add the tenant predicate.
5. At the end of the filter chain, the tenant context is restored/cleared.

### Public request

1. `PublicCorsFilter` resolves the public key, checks the `Origin` against `allowedOrigins`, and adds CORS headers.
2. `PublicWidgetFilter` resolves an active tenant, applies a token-bucket rate limit for `/chat`, binds `TenantContext`, and clears it after the request.
3. The controller resolves the tenant again by path key, but never trusts a request-body tenant id.
4. SSE work runs on a `chatExecutor` thread. A `TaskDecorator` captures and propagates `TenantContext`; `ChatStreamService` also sets it defensively.

## 6. Upload and learning flow

### Upload (synchronous)

```text
POST /api/v1/documents (multipart, up to 20 files)
  → validate extension / size / non-empty
  → object key tenants/{tenantId}/documents/{docId}/{name}
  → MinIO put
  → insert knowledge_documents(status=UPLOADED)
  → return DocumentResponse
```

If the DB insert fails, the object is removed. File contents are not read into memory here; the multipart stream is passed to MinIO.

### Learn (asynchronous)

```text
POST /documents/learn {documentIds}
  → validate all documents belong to current tenant
  → reserve document ids in an in-process active set
  → insert ingestion_job(QUEUED, document_ids)
  → submit to ingestionExecutor
  → 202 {jobId,status,total}

Worker:
  → job RUNNING
  → for each document:
      → status PROCESSING, clear error
      → MinIO get, PDFBox/POI extract
      → max chars truncation
      → chapter split
      → LLM document classification + summary (fallback heuristic)
      → LLM chapter summaries (fallback extractive)
      → chunk with overlap and page tracking
      → batch embeddings (fallback: null vectors)
      → transaction: delete old chapters/chunks, insert new, update doc READY
      → update job progress
      → on failure: doc FAILED + errorMessage; continue next document
  → job COMPLETED / PARTIAL / FAILED
  → release active document ids
```

The worker deliberately performs LLM calls **outside** long database transactions. A short transaction persists the result only after all external work succeeds.

## 7. Chat flow

```text
POST /api/v1/public/embed/{key}/chat[/stream]
  → CORS + origin allowlist + rate limit (filters)
  → tenant by public key
  → normalize visitor id
  → find session (id + visitor + tenant) or create
  → load last N messages for conversation history
  → save user message
  → build retrieval query = previous user message + current question
  → hybrid retrieval (vector + lexical, RRF)
  → build prompt with numbered sources
  → stream LLM tokens as SSE delta events
  → persist assistant message and sources
  → done event
```

Non-stream `/chat` runs the same logic and collects the stream into a single response. The widget uses it only as a fallback when streaming is unavailable.

## 8. SSE state machine

```text
client POST
  │
  ├─ meta    { sessionId, messageId }
  ├─ sources { sources: [...] }
  ├─ delta   { text }        (0..n)
  ├─ done    { messageId, elapsedMs }
  │
  └─ or error { code, message }
```

- `SseStream` serializes all writes and schedules a comment heartbeat every 15 seconds.
- If the client disconnects, sending a delta returns `false`; the RAG callback throws and aborts the LLM stream.
- `SseEmitter` timeout is 180 seconds; the AI request timeout defaults to 120 seconds.
- Nginx must use `proxy_buffering off` for `/api/v1/public/embed/*/chat/stream`; otherwise tokens arrive in bursts.

## 9. Degradation behavior

| Failure | Behavior |
| --- | --- |
| Ollama chat down | If no token was emitted, extractive answer from retrieved chunks; if partial, note "回答生成中断" |
| Embedding model down | Chunks saved without vectors; lexical retrieval still works; re-learn later |
| No retrieval hits | Fixed "知识库中暂未找到" answer, no hallucinated sources |
| MinIO down on upload | Upload fails with 500 `STORAGE_FAILED`; no DB row |
| MinIO down on learn | Document marked FAILED |
| Worker process crashes | On next startup, `StaleStateRecovery` marks PROCESSING docs and QUEUED/RUNNING jobs as failed |
| AI summary fails | Heuristic title/category/extractive summary |
| Rate limit exceeded | HTTP 429 `RATE_LIMITED` with `Retry-After` |

## 10. Design decisions

| Decision | Rationale |
| --- | --- |
| pgvector instead of Chroma as primary | One transactional system of record, one backup, explicit tenant predicates |
| Hibernate `@TenantId` + explicit native filters | Defense in depth; native retrieval cannot rely on Hibernate |
| JSON text columns for small lists | Portable across PostgreSQL/H2 tests; avoids JSONB validation complexity |
| Assigned UUIDs in Java | IDs are available before insert (SSE message id, object keys, chunk vectors) |
| In-process executors | Sufficient for a single-container private deployment; documented scaling path |
| In-process token buckets | Simple and dependency-free; require Redis/gateway for multiple replicas |
| AngularJS | Explicit user requirement; isolated admin SPA; widget is framework-free |
| Model via OpenAI-compatible API | Swap Ollama/vLLM/LM Studio/cloud without code changes |

## 11. Failure domain notes

- A single server replica is assumed for ingestion workers and stale recovery.
- The public key is an identifier, not a secret; origin checks and rate limits reduce abuse but cannot make a browser-embedded key secret.
- Model output is untrusted. The widget renders it as text/DOM, never as raw HTML.
- Tenant deletion is not exposed; use SQL with care, it cascades all tenant data.
