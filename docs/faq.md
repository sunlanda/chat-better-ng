# FAQ

## Is ChromaDB enough?

For a single-tenant prototype with a few hundred documents, yes. For this multi-tenant product, no — not as the only database. See [chroma-vs-pgvector.md](chroma-vs-pgvector.md). This repo uses PostgreSQL + pgvector.

## Why AngularJS in 2026?

Because the requirement explicitly asked for AngularJS. AngularJS 1.8 reached end-of-life in December 2021; it is used only in the isolated admin SPA. The embeddable widget is framework-free. For long-term production, plan a migration to Angular/React while keeping the backend API unchanged.

## Which models are used?

Defaults:

- Chat: `qwen2.5:1.5b-instruct` (lightweight, Chinese-capable).
- Embedding: `bge-m3` (1024 dimensions, good multilingual/Chinese retrieval).

You can point `AI_BASE_URL` at any OpenAI-compatible endpoint and set `AI_CHAT_MODEL` / `AI_EMBEDDING_MODEL`. A different embedding dimension requires a schema migration.

## Does it work without a GPU?

Yes. Ollama runs on CPU; the 1.5B model is usable for a demo/small deployment, but latency is higher than on GPU. bge-m3 embedding also takes CPU time. For production traffic, use a GPU or a hosted embedding/chat API.

## Does it work without Ollama / AI at all?

Yes, with `AI_ENABLED=false`. Uploading/learning still extracts text, chapters and chunks; retrieval falls back to pg_trgm lexical search; answers use an extractive template. Quality is lower. This is useful for offline demos and for separating ingestion from generation.

## Are scanned PDFs supported?

No OCR in v1. PDFBox extracts the text layer only. A scanned/image-only PDF fails with "未提取到文本内容". Add PaddleOCR/Tesseract and feed the OCR text into the same chapter/chunk pipeline.

## How do I add a new customer/tenant?

Set `PLATFORM_ADMIN_KEY` and call `POST /api/v1/platform/tenants` from a trusted server (see README and [multi-tenancy.md](multi-tenancy.md)). Or use SQL/seed for a one-off. There is no platform-admin UI in v1.

## How is tenant isolation enforced?

Three layers: Hibernate `@TenantId` automatic predicates, explicit `tenant_id` in native SQL, and tenant-prefixed object keys. The public key resolves the tenant; request bodies never choose a tenant. See [multi-tenancy.md](multi-tenancy.md).

## Why does the widget need a public key?

The key identifies the tenant and its widget settings. It is embedded in HTML, so treat it as public. Security relies on the origin allowlist, rate limits, and the fact that the knowledge base should not contain secrets. Rotate the key if it is abused.

## CORS is failing. What origin do I add?

The exact browser origin: scheme + host + port. `https://example.com` and `https://www.example.com` are different. No trailing path. For local dev, add `http://localhost:5500` or whichever port serves your page.

## SSE tokens arrive all at once.

A proxy or CDN is buffering the response or compressing `text/event-stream`. Disable `proxy_buffering`, caching and gzip for `/api/v1/public/embed/*/chat/stream`. Spring's compression excludes SSE, but Nginx/Apache/CDN may not.

## Documents are READY but chat says "not found".

Check:

```sql
select count(*), count(embedding) from knowledge_chunks where tenant_id = '...';
```

If `embedding` is null, the embedding model was down during learning — wait for `ollama-init`, then re-learn. Also confirm the question is covered by the documents; hybrid retrieval has thresholds.

## Can I use Word `.doc` files?

Yes, via Apache POI HWPF. Complex legacy formatting may extract poorly; convert to DOCX/PDF for best results.

## How large can a knowledge base be?

The app caps 400 chunks/document and 30 MB/file, but the practical limit is PostgreSQL/pgvector memory and Ollama latency. HNSW on a few million chunks is plausible on a well-sized machine; test with your data. For much larger scale, consider a dedicated vector store behind the retrieval service.

## How do I back up?

`pg_dump` the database and mirror the MinIO bucket; back them up around the same time. Models can be re-pulled. See [operations.md](operations.md).

## Can I run multiple server replicas?

Not safely with the current in-process ingestion reservation, rate limiter and startup stale recovery. See [deployment.md](deployment.md) and [multi-tenancy.md](multi-tenancy.md) for the required changes.

## How do I change the admin password?

Use the login token and `POST /api/v1/auth/password` (see [security.md](security.md)). Changing `SEED_ADMIN_PASSWORD` only affects a first-time seed; it does not update an existing user.

## Why is my admin page blank at `/admin/documents`?

The admin uses hash routes. Use `/admin/#/documents` (or navigate from the dashboard). Direct nested paths are not server routes.

## Is there a Docker image on a registry?

No, the Compose setup builds `server/Dockerfile` locally. Push it to your own registry for production deployments.

## Can I customize the widget beyond the admin settings?

Yes, edit `client/widget/chat.js` and its CSS-in-JS. Keep the public API contract and Shadow DOM isolation. Rebuild/redeploy the server so the new `chat.js` is packaged, then bust the browser cache (change the filename or add a query string).
