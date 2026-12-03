# chat-better-ng API Contract (v1)

> This file is the implementation contract shared by the server, the AngularJS
> admin console, and the embeddable widget. All paths are relative to the server
> origin unless stated otherwise.

## Conventions

- JSON uses UTF-8, `snake_case` is **not** used; field names are `camelCase`.
- Timestamps are ISO-8601 UTC strings, e.g. `2026-11-26T05:00:00Z`.
- Admin endpoints require `Authorization: Bearer <JWT>`.
- Tenant is always derived from the JWT or the public key. A request body must
  never be trusted to choose a tenant.
- Errors use RFC 7807 `application/problem+json`:
  ```json
  {
    "type": "https://chat-better.ng/errors/not-found",
    "title": "Not found",
    "status": 404,
    "detail": "Document not found",
    "code": "DOCUMENT_NOT_FOUND",
    "traceId": "..."
  }
  ```
- Pagination: `page` is zero-based, `size` defaults to 20, max 100.
  Responses contain `items`, `page`, `size`, `total`.

## Auth

### POST `/api/v1/auth/login`

```json
{ "tenantSlug": "demo", "email": "admin@demo.local", "password": "ChangeMe123!" }
```

Response `200`:

```json
{
  "token": "<jwt>",
  "expiresAt": "2026-11-27T05:00:00Z",
  "user": { "id": "uuid", "email": "admin@demo.local", "displayName": "Demo Admin", "role": "OWNER" },
  "tenant": { "id": "uuid", "slug": "demo", "name": "Demo Workspace", "publicKey": "pk_demo_..." }
}
```

Invalid credentials return `401` with code `INVALID_CREDENTIALS`. Disabled tenant
returns `403` with code `TENANT_DISABLED`. Login is rate-limited per client IP
and returns `429 RATE_LIMITED` when exceeded.

### POST `/api/v1/auth/password`

Requires a bearer token.

```json
{ "currentPassword": "ChangeMe123!", "newPassword": "a-new-long-password" }
```

`204 No Content` on success. Errors: `CURRENT_PASSWORD_INVALID`,
`PASSWORD_UNCHANGED`.

### GET `/api/v1/auth/me`

```json
{
  "user": { "id": "uuid", "email": "admin@demo.local", "displayName": "Demo Admin", "role": "OWNER" },
  "tenant": { "id": "uuid", "slug": "demo", "name": "Demo Workspace", "publicKey": "pk_demo_..." }
}
```

## Knowledge documents (admin)

Document shape:

```json
{
  "id": "uuid",
  "fileName": "product-manual.pdf",
  "contentType": "application/pdf",
  "sizeBytes": 128000,
  "status": "UPLOADED",
  "title": "Product Manual",
  "category": "Product Documentation",
  "summary": "Short document summary",
  "chapterCount": 0,
  "chunkCount": 0,
  "errorMessage": null,
  "createdAt": "2026-11-26T05:00:00Z",
  "learnedAt": null
}
```

`status` is one of `UPLOADED`, `PROCESSING`, `READY`, `FAILED`.

### GET `/api/v1/documents?page=0&size=20&status=READY&q=manual`

Response: `{ "items": [Document], "page": 0, "size": 20, "total": 1 }`.

### POST `/api/v1/documents` (multipart/form-data)

Fields: `files` (repeatable, required, PDF/DOC/DOCX/TXT/MD, max 30 MB per file).
Up to 20 files per request. Response `201`:

```json
{
  "documents": [Document],
  "errors": [
    { "fileName": "legacy.bin", "message": "仅支持 PDF、Word (.doc/.docx)、TXT、Markdown" }
  ]
}
```

A batch is partially successful: valid files are stored and returned, invalid ones
appear in `errors` (same `fileName`). The client should match documents by
`fileName`, not by array index.

### GET `/api/v1/documents/{id}`

Returns a Document plus chapters:

```json
{
  "document": { },
  "chapters": [
    { "id": "uuid", "ordinal": 1, "title": "Getting started", "summary": "..." }
  ]
}
```

### DELETE `/api/v1/documents/{id}`

`204` on success. Also removes the stored object and all chunks.

### GET `/api/v1/documents/{id}/download`

Requires a bearer token. Streams the original file with
`Content-Disposition: attachment`. Cross-tenant ids return `404`.

### POST `/api/v1/documents/learn`

```json
{ "documentIds": ["uuid", "uuid"] }
```

Starts an asynchronous batch ingestion job. Response `202`:

```json
{ "jobId": "uuid", "status": "QUEUED", "total": 2 }
```

At most 50 documents per request.

### GET `/api/v1/jobs/{id}`

```json
{
  "id": "uuid",
  "status": "RUNNING",
  "total": 3,
  "processed": 1,
  "failed": 0,
  "errorMessage": null,
  "createdAt": "...",
  "completedAt": null
}
```

`status` is one of `QUEUED`, `RUNNING`, `COMPLETED`, `PARTIAL`, `FAILED`.

### GET `/api/v1/jobs?page=0&size=20`

Response: paginated jobs.

## Settings (admin)

### GET `/api/v1/settings`

```json
{
  "tenant": { "id": "uuid", "slug": "demo", "name": "Demo Workspace", "publicKey": "pk_demo_..." },
  "widget": {
    "title": "Demo Assistant",
    "welcomeMessage": "Hi! How can I help?",
    "primaryColor": "#4f46e5",
    "position": "BOTTOM_RIGHT",
    "allowedOrigins": ["http://localhost:3000"]
  },
  "ai": { "chatModel": "qwen2.5:1.5b-instruct", "embeddingModel": "bge-m3", "enabled": true }
}
```

### PUT `/api/v1/settings/widget`

```json
{
  "title": "Demo Assistant",
  "welcomeMessage": "Hi! How can I help?",
  "primaryColor": "#4f46e5",
  "position": "BOTTOM_RIGHT",
  "allowedOrigins": ["http://localhost:3000", "https://example.com"]
}
```

Response `200`: `{ "widget": { ... } }`. `allowedOrigins` may contain `"*"`,
but that disables origin protection and is documented as unsafe.

### POST `/api/v1/settings/public-key/rotate`

Response `200`: `{ "publicKey": "pk_demo_..." }`. The old key stops working
immediately.

## Public widget API

These endpoints are called cross-origin by `chat.js`. They never accept a
tenant id. The path key resolves the tenant. Server-side checks:
`allowedOrigins` (when configured), per-IP/per-tenant token-bucket rate limit,
message length ≤ 2,000 chars, body ≤ 16 KB.

### GET `/api/v1/public/embed/{publicKey}/config`

```json
{
  "tenantName": "Demo Workspace",
  "title": "Demo Assistant",
  "welcomeMessage": "Hi! How can I help?",
  "primaryColor": "#4f46e5",
  "position": "BOTTOM_RIGHT",
  "locale": "zh-CN",
  "suggestions": ["How do I install it?", "What is included?"]
}
```

### POST `/api/v1/public/embed/{publicKey}/chat`

```json
{
  "message": "How do I install it?",
  "sessionId": "uuid or null",
  "visitorId": "client-generated-stable-id"
}
```

Response `200`:

```json
{
  "sessionId": "uuid",
  "messageId": "uuid",
  "answer": "…",
  "sources": [
    {
      "documentId": "uuid",
      "documentTitle": "Product Manual",
      "chapterTitle": "Installation",
      "pageNumber": 12,
      "snippet": "…",
      "score": 0.82
    }
  ]
}
```

`pageNumber` is present for PDFs where the page was tracked; otherwise it may be
absent. `score` is `max(cosine, lexical)` clamped to 0..1, not a calibrated
probability. Chat endpoints are rate-limited per tenant + client IP and return
`429 RATE_LIMITED` with `Retry-After` when exceeded.

### POST `/api/v1/public/embed/{publicKey}/chat/stream`

Same request body. Response `200` with `Content-Type: text/event-stream`.
Ordered events:

```
event: meta
data: {"sessionId":"uuid","messageId":"uuid"}

event: sources
data: {"sources":[{...}]}

event: delta
data: {"text":"Hello"}

event: delta
data: {"text":" there"}

event: done
data: {"messageId":"uuid","elapsedMs":842}

```

`event: error` carries `{"code":"...","message":"..."}`. Comment lines
(`: heartbeat`) keep proxies alive. The server sends `Cache-Control: no-cache`,
`X-Accel-Buffering: no`, and `Connection: keep-alive`.

The HTTP response headers include CORS headers when the tenant's
`allowedOrigins` permits the request's `Origin`. Invalid/disallowed origins
return `403 ORIGIN_NOT_ALLOWED`; invalid public keys return `404 EMBED_NOT_FOUND`.

## Platform tenant provisioning (optional)

Enabled only when `PLATFORM_ADMIN_KEY` is non-empty. This endpoint is for
trusted server-side onboarding, not for browsers.

### POST `/api/v1/platform/tenants`

Header: `X-Platform-Key: <PLATFORM_ADMIN_KEY>`

```json
{
  "slug": "acme",
  "name": "Acme 客服",
  "adminEmail": "admin@acme.example",
  "adminPassword": "a-strong-password",
  "adminDisplayName": "Acme Owner"
}
```

Response `201`:

```json
{
  "tenant": { "id": "uuid", "slug": "acme", "name": "Acme 客服", "publicKey": "pk_..." },
  "user": { "id": "uuid", "email": "admin@acme.example", "displayName": "Acme Owner", "role": "OWNER" },
  "message": "租户已创建。请登录后台配置允许接入的网站域名。"
}
```

`404 PLATFORM_API_DISABLED` when no key is configured; `401 PLATFORM_KEY_INVALID`
when the header is wrong; `409 TENANT_EXISTS` for a duplicate slug. New tenants
start with an empty `allowedOrigins` list (external embedding blocked until the
admin configures domains).

## Health

`GET /actuator/health` is public and returns `{"status":"UP"}` when the
application and database are healthy. Object-storage and model readiness are
not part of the default health aggregate; monitor the container/model logs
separately. `GET /actuator/info` is public. Other actuator endpoints require an
admin JWT.
