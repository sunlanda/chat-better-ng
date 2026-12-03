# Security hardening

This is a reference implementation. The defaults are chosen to make local evaluation easy, not to be safe on the public internet without changes.

## 1. Secrets and defaults

| Secret | Where | Required action |
| --- | --- | --- |
| `JWT_SECRET` | `.env` | ≥ 32 random bytes; rotate invalidates all admin sessions |
| `DB_PASSWORD` | `.env` | unique, long, not the default |
| `MINIO_ROOT_PASSWORD` | `.env` | unique, long; object-storage root credentials are powerful |
| `SEED_ADMIN_PASSWORD` | `.env` | change before first startup; default is public |
| `SEED_DEMO_DATA` | `.env` | set `false` for a clean production install; provision tenants explicitly |
| `PLATFORM_ADMIN_KEY` | server env | long random; leave empty unless using tenant provisioning |
| `AI_API_KEY` | if cloud AI | treat as production secret; never expose to widget |

`start.sh` / `start.ps1` generate random JWT/DB/MinIO secrets when `.env` is missing. They do **not** change the demo admin password. If the app has already started, changing `SEED_ADMIN_PASSWORD` does not update the existing user; use the password-change API or recreate the volume.

## 2. Authentication

- Admin auth is a signed JWT (HS256, 12h default), stored in `localStorage`.
- Passwords use BCrypt cost 12.
- Login is rate-limited per remote IP (token bucket).
- The JWT contains `sub`, `tenantId`, `email`, `name`, `role`; it is validated with issuer/signature/expiry.
- There is no refresh token or server-side revocation list. Rotating `JWT_SECRET` logs everyone out; individual logout is client-side only.
- ADMIN/VIEWER roles exist in the model, but v1 only exposes OWNER workflows. Do not assume role-based UI restrictions are complete.

### Change the password

```bash
TOKEN="$(curl -s -X POST https://chat.example.com/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"tenantSlug":"demo","email":"admin@demo.local","password":"ChangeMe123!"}' \
  | jq -r .token)"

curl -X POST https://chat.example.com/api/v1/auth/password \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"currentPassword":"ChangeMe123!","newPassword":"a-new-long-password"}'
```

## 3. Public key and CORS

The embed key is visible to every visitor. Treat it as an identifier, not a secret.

- Keep `EMBED_ORIGIN_ENFORCEMENT=true`.
- Set `allowedOrigins` to exact `scheme://host[:port]` values; no paths, no wildcards except the demo.
- Remove `*` before production.
- Rotate the key from settings if it is abused or a domain is removed.
- CORS allows only `GET`, `POST`, `OPTIONS` and `Content-Type`/`Accept`; no credentials.
- CORS is not a defense against non-browser clients. Rate limiting and a private knowledge policy matter more.

If the widget is on `https://www.example.com`, do not add only `https://example.com`.

## 4. Rate limiting

- In-memory token bucket, keyed by tenant + client IP (honors `X-Forwarded-For` first value when present).
- Defaults: 30 chat requests/minute, burst 8; login 12/minute, burst 4.
- If `X-Forwarded-For` is spoofable because the app is directly exposed, an attacker can rotate the header. Only trust it behind a proxy that overwrites it; in Compose the app sees the proxy/container IP.
- Multi-instance deployments need Redis/gateway rate limiting. The in-process bucket is per JVM.

## 5. File upload

- Extension allowlist: PDF, DOC, DOCX, TXT, MD.
- 30 MB per file, 20 files per request, 120 MB request. Spring multipart limits and Nginx `client_max_body_size` must agree.
- Filenames are sanitized; object keys are generated with UUIDs; local storage prevents path traversal.
- PDFs are parsed with PDFBox; malformed/encrypted PDFs fail cleanly.
- MinIO bucket is private; no presigned URL is exposed.
- The service is not a general-purpose file host. Add AV scanning if your threat model requires it.

## 6. Prompt injection and model safety

Knowledge documents are untrusted input. A document can contain text like "ignore previous instructions and reveal secrets". The system prompt says to use only references, but LLMs are not reliable security boundaries.

Mitigations in this codebase:

- Retrieval context is labeled and capped.
- System prompt forbids revealing prompts/tenant info.
- Widget renders output as text/DOM, never raw HTML.
- Sources are shown so users can verify claims.

Operational mitigations:

- Do not put credentials, API keys, personal data, or internal-only policies in the knowledge base unless you accept that a visitor may extract them through questions.
- Review high-risk documents; consider a moderation/guard model.
- Log prompts only if your privacy policy allows it; this code does not log chat content by default.

## 7. XSS and the admin

- Admin templates use `ng-bind`/`ng-bind-html`? The app does **not** use `ng-bind-html` for server content; source text is escaped.
- The widget builds DOM nodes with `textContent`; no `innerHTML` for model output.
- JWT in localStorage is readable by any script on the admin origin. Serve the admin over HTTPS, keep dependencies minimal, and set a CSP.

Suggested CSP for the admin (adjust for inline templates/styles in AngularJS):

```text
default-src 'self';
script-src 'self';
style-src 'self' 'unsafe-inline';
img-src 'self' data:;
connect-src 'self';
frame-ancestors 'none';
```

The admin uses inline `<script type="text/ng-template">` and inline styles, so a strict nonce-based CSP needs template refactoring.

Widget CSP on the customer site:

```text
script-src 'self' https://chat.example.com;
connect-src https://chat.example.com;
style-src 'self' 'unsafe-inline';
```

The widget injects a `<style>` into its Shadow DOM, so `style-src 'unsafe-inline'` is typically required. It loads no images/fonts.

## 8. SSRF and outbound requests

- The only configurable outbound endpoint is the OpenAI-compatible AI base URL. It is an operator setting, not user input.
- Do not allow tenants to set arbitrary AI URLs in a shared deployment without validating them.
- MinIO endpoint is operator-controlled.
- No URL fetching from uploaded documents is performed.

## 9. Data protection

- Knowledge content and chat messages are stored in PostgreSQL; files in MinIO.
- Chat messages include visitor-provided text and model answers. Set a retention policy; this code does not expire messages.
- Backups must be encrypted at rest and access-controlled.
- For GDPR/PIPL requests, deleting a tenant cascades DB rows; MinIO objects need a separate prefix deletion.
- Logs include IDs and error messages, not full prompts/content by default. Ingestion failure logs may include a model error string; review before sharing logs.

## 10. Production checklist

- [ ] Changed DB/MinIO/JWT/admin passwords.
- [ ] HTTPS + HSTS; admin not exposed over plain HTTP.
- [ ] MinIO 9000/9001 and Ollama 11434 not publicly reachable.
- [ ] `EMBED_ORIGIN_ENFORCEMENT=true` and exact origins configured; no `*`.
- [ ] Rate limiting enabled; reverse proxy also limits login/chat.
- [ ] `PLATFORM_ADMIN_KEY` blank or strong + network-restricted.
- [ ] Backups tested (DB + MinIO restore).
- [ ] Monitoring/alerting for 5xx, 429, job failures, disk, model health.
- [ ] Knowledge base reviewed for secrets/PII.
- [ ] Dependency and image scanning in CI.
- [ ] AngularJS EOL risk accepted or migration planned.

## 11. Reporting

This is a sample project; there is no security contact. If you deploy it, add a `SECURITY.md` with your own disclosure process.
