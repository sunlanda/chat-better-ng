# Multi-tenancy and data isolation

## 1. What "tenant" means here

A tenant is one customer workspace. It owns:

- admin users,
- knowledge documents / chapters / chunks,
- ingestion jobs,
- chat sessions / messages,
- widget settings and a public embed key.

The same deployment can serve multiple tenants. The demo data seeds one tenant (`demo`); additional tenants can be created with the optional platform provisioning endpoint.

## 2. Identities

| Actor | Credential | Tenant is taken from |
| --- | --- | --- |
| Admin SPA | JWT bearer token | `tenantId` claim, signed |
| Embed widget | Public key in URL | `tenants.public_key` lookup |
| Platform onboarding | `X-Platform-Key` header | tenant table (not a tenant-scoped operation) |
| Browser origin | `Origin` header | checked against the resolved tenant's allowlist |

The API **never** accepts `tenantId` in a request body for admin or public operations. A missing/wrong public key returns 404; a cross-tenant document id returns 404 because the Hibernate filter hides it.

## 3. Enforcement layers

### 3.1 Request context

`TenantContext` is a `ThreadLocal<UUID>`:

- JWT filter sets it for admin requests.
- `PublicWidgetFilter` sets it after resolving the public key.
- Ingestion and SSE executors propagate it via `TaskDecorator`; workers also set it explicitly.
- Filters restore the previous value and clear at the end.

`TenantIdentifierResolver` feeds Hibernate the current UUID, or a sentinel for non-tenant operations (tenant lookup, login before context is set).

### 3.2 Hibernate discriminator

Every tenant-owned entity has:

```java
@TenantId
@Column(name = "tenant_id", nullable = false, updatable = false)
private UUID tenantId;
```

Hibernate automatically:

- adds `tenant_id = ?` to selects/updates/deletes for those entities,
- fills `tenant_id` on insert,
- rejects a different tenant value when persisting.

This is tested in `TenantIsolationTest` with two tenants and a repository `findAll()`: tenant A sees only A's document.

### 3.3 Native SQL

Retrieval and vector writes use `JdbcTemplate`, which bypasses Hibernate. Every such query includes an explicit predicate:

```sql
WHERE c.tenant_id = ?
```

and writes include `AND tenant_id = ?` in the update. A code review checklist item is: **any new native query must bind tenant_id first.**

### 3.4 Object storage

MinIO keys are namespaced:

```text
tenants/{tenantId}/documents/{documentId}/{sanitizedFileName}
```

Cross-tenant object access would require knowing both UUIDs and bypassing the API; there is no public object URL. The download endpoint first loads the document through the tenant-filtered repository.

### 3.5 Database schema

- `tenant_id` is `NOT NULL` and has a cascading FK to `tenants`.
- Composite indexes start with `tenant_id`.
- Unique constraints include `tenant_id` where relevant (`users(tenant_id, lower(email))`).
- Job `document_ids` are UUIDs validated against the tenant's repository before work starts.
- Chapter/chunk ordinals are unique per document, not globally.

### 3.6 Chat sessions

A public request may supply `sessionId` and `visitorId`. The server finds the session with **both** `session_id` and `visitor_id` under the current tenant. If either is wrong, a new session is created instead of leaking the old one. Message history is queried by session id under the tenant filter.

### 3.7 Caches and rate limits

- No cross-tenant entity cache is enabled (Hibernate second-level cache is off).
- Rate-limit keys include the tenant UUID and client IP.
- Public config is not cached in-process; PostgreSQL is queried each time (a CDN can cache for 60 seconds by response headers).

## 4. Public key and origin checks

The public key is intentionally visible in the customer's HTML. It is an identifier, not a bearer secret.

Protections:

- `allowedOrigins` per tenant, checked on every public request when `EMBED_ORIGIN_ENFORCEMENT=true`.
- `*` is allowed for demos but should be removed in production.
- Empty `allowedOrigins` allows only same-origin requests (for the admin playground); external sites must be added explicitly.
- Per-IP/per-tenant token-bucket rate limit on chat endpoints.
- Rotating the key invalidates the old one immediately.

Origin checks stop casual cross-site embedding, not a server-side attacker who can forge `Origin` with curl. The public key is designed to be public; do not use it as an authentication secret for sensitive data. The knowledge base should not contain secrets you would not expose to every website visitor who can ask questions.

## 5. Onboarding a new tenant

Enable platform provisioning:

```bash
PLATFORM_ADMIN_KEY=<long-random-value>
```

Then call from a trusted server:

```bash
curl -X POST https://chat.example.com/api/v1/platform/tenants \
  -H "Content-Type: application/json" \
  -H "X-Platform-Key: $PLATFORM_ADMIN_KEY" \
  -d '{"slug":"acme","name":"Acme","adminEmail":"admin@acme.example","adminPassword":"..."}'
```

The new tenant starts with:

- no allowed origins (so external embedding is blocked until configured),
- a generated public key,
- one OWNER user,
- default widget copy/theme.

The platform endpoint is disabled when the key is blank. It is rate-limit-free by design for server-side use; put it behind network restrictions if exposed.

## 6. Threat model

| Threat | Mitigation | Residual risk |
| --- | --- | --- |
| Tenant A guesses B's document UUID | Hibernate filter returns 404 | None if all queries use entities/repositories |
| Native SQL forgets tenant filter | Code review + explicit test checklist | A future query can regress; add integration tests |
| Attacker steals public key | Origin allowlist + rate limit + rotate | Key is public by design; abuse is possible |
| Attacker spoofs Origin | Not preventable at app layer | Do not put secrets in the knowledge base |
| Prompt injection in a document | System prompt says reference-only; output escaped | LLM may still be influenced; evaluate and sanitize |
| SQL injection | Prepared statements / JdbcTemplate params | None known |
| File path traversal | Object keys generated, local storage resolves under root | None known |
| Cross-tenant object read via MinIO | Private bucket, no presigned URLs exposed | Compromised MinIO credentials = all data |
| Admin token theft | 12h JWT, localStorage | XSS on admin origin would steal it; use CSP/HTTPS |

## 7. Defense-in-depth option: PostgreSQL RLS

The current implementation enforces isolation in the application. A stronger deployment can add Row-Level Security:

1. Create a non-owner DB role for the app.
2. `ALTER TABLE ... ENABLE ROW LEVEL SECURITY;`
3. Policy: `tenant_id = current_setting('app.tenant_id')::uuid`.
4. At the start of each transaction, `SET LOCAL app.tenant_id = '...'`.

This is **not enabled by default** because setting the GUC reliably with pooled connections requires a transaction-aware connection interceptor (or Hibernate `MultiTenantConnectionProvider`). If you add it, test with PgBouncer and async workers. It is an excellent second layer, not a replacement for the current predicates.

## 8. Multi-instance caveats

The current design assumes one application replica:

- `activeDocuments` is an in-process set that prevents duplicate learning of the same document.
- Token-bucket rate limiting is in memory.
- `StaleStateRecovery` marks all QUEUED/RUNNING jobs as failed at startup. With two replicas, a healthy replica's job could be marked failed by a restarting replica.

For horizontal scaling:

- Move ingestion to a real queue (RabbitMQ/SQS/Redis Streams) with DB row locks, not a process-local set.
- Use Redis or the reverse proxy for rate limiting.
- Remove/guard `StaleStateRecovery` and use job leases/heartbeats.
- Keep a single writer for the active job or use `SELECT ... FOR UPDATE SKIP LOCKED`.
- Put SSE behind a load balancer that supports long-lived connections.

## 9. Testing isolation

`server/src/test/java/com/chatbetter/tenant/TenantIsolationTest.java` verifies the discriminator with H2. To test the production path, add a Testcontainers PostgreSQL test and assert:

- tenant A cannot `findById` tenant B's doc/chunk/job/session/message,
- a native retrieval query with tenant A never returns B's chunk,
- MinIO keys include the tenant prefix,
- a public key cannot create a session under another tenant.

The current smoke test also logs in as the demo tenant, uploads, learns, and chats through the real HTTP stack with H2.
