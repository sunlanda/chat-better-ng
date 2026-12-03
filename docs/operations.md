# Operations

## 1. Health and logs

```bash
docker compose ps
docker compose logs -f server
docker compose logs -f ollama-init
curl -fsS http://localhost:8080/actuator/health | jq
```

Actuator exposes `health`, `info`, `metrics`, `prometheus` (see `application.yml`). Only `health`/`info` are public; the rest require admin auth in the current security rules (actuator paths outside the public list are authenticated). Do not expose `/actuator` to the internet without a proxy rule.

## 2. Common checks

### Is the database healthy?

```bash
docker compose exec db pg_isready -U chatbetter -d chatbetter
docker compose exec db psql -U chatbetter -d chatbetter -c "select status, count(*) from knowledge_documents group by status;"
docker compose exec db psql -U chatbetter -d chatbetter -c "select count(*) filter (where embedding is null) as missing_vectors, count(*) from knowledge_chunks;"
```

### Is the bucket there?

```bash
docker compose exec minio true  # container alive
# use MinIO console at :9001 with credentials from .env
```

### Is Ollama serving the models?

```bash
docker compose exec ollama ollama list
curl -s http://localhost:11434/v1/models | jq
```

### Did learning stall?

Check the job:

```sql
select id, status, total, processed, failed, created_at, started_at, completed_at, error_message
from ingestion_jobs order by created_at desc limit 10;
```

If the app restarted, `StaleStateRecovery` marks in-flight jobs/docs as failed. Re-run learning from the admin.

## 3. Backup

### PostgreSQL

```bash
mkdir -p backups
docker compose exec -T db pg_dump -U chatbetter -Fc chatbetter > backups/chatbetter-$(date +%F).dump
```

Restore:

```bash
docker compose stop server
docker compose exec -T db dropdb -U chatbetter --if-exists chatbetter
docker compose exec -T db createdb -U chatbetter chatbetter
docker compose exec -T db pg_restore -U chatbetter -d chatbetter < backups/chatbetter-2026-01-01.dump
docker compose start server
```

For production, use `pg_dump` with a consistent snapshot/PITR (WAL archiving), not a live container filesystem copy.

### Object storage (Silo / MinIO / S3)

The objects are needed for re-learning; the DB alone is not enough. Mirror the bucket:

```bash
# from a host with mc installed
mc alias set chatbetter http://localhost:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD"
mc mirror --preserve chatbetter/chatbetter ./backups/minio
```

Restore:

```bash
mc mirror --preserve ./backups/minio chatbetter/chatbetter
```

If you use `STORAGE_TYPE=local`, back up `LOCAL_STORAGE_DIR` with `rsync`/`tar`.

### Models

Ollama model volumes are large but reproducible with `ollama pull`. Back them up only for air-gapped deployments.

### Consistency

Back up PostgreSQL and MinIO around the same time. If files are newer than the DB, orphaned objects are harmless; if files are missing, documents will fail on re-learn. There is no automated cross-store consistency job in v1.

## 4. Re-learning and re-indexing

Re-learn one document:

1. Admin → 知识库 → 详情 → 重新学习.
2. Or `POST /api/v1/documents/learn` with the document id.

Re-learn all documents after changing:

- chunk size/overlap,
- embedding model/dimension,
- extraction code,
- classification/summary prompts (optional).

There is no CLI bulk re-learn command yet; select documents in the admin (up to 50 per job) or script the API. Re-learning deletes old chapters/chunks and inserts new ones transactionally.

## 5. Rotate the public key

Admin → 嵌入设置 → 轮换公开 Key. The old key stops working immediately; every embedded site must update its snippet. Coordinate with customers before rotating.

## 6. Change the model

1. Pull the model in Ollama.
2. Change `AI_CHAT_MODEL` and restart the server (no schema change for chat models).
3. For embedding models, verify the dimension and update the pgvector column/index if it differs.
4. Re-learn all documents.
5. Run a small question set to compare quality and latency.

If the new model is incompatible with the OpenAI API shape, point `AI_BASE_URL` at an adapter/gateway; the client expects `/chat/completions` and `/embeddings`.

## 7. Disk growth

Watch:

- `pg_data` — chunks, embeddings, chat messages.
- `minio_data` — original files (largest).
- `ollama_data` — model weights.
- Docker logs — rotate with `docker compose logs` and a logging driver.

Chat messages are not auto-expired. Add a retention job if needed:

```sql
DELETE FROM chat_messages WHERE created_at < now() - interval '90 days';
DELETE FROM chat_sessions s WHERE s.last_message_at < now() - interval '90 days'
  AND NOT EXISTS (SELECT 1 FROM chat_messages m WHERE m.session_id = s.id);
```

Run this in a transaction and back up first.

## 8. Upgrades

- Back up DB + MinIO.
- Pull/build new images.
- Flyway applies new migrations at startup.
- Watch startup logs for migration errors; the app exits if validation/migration fails.
- Keep the previous image tag for rollback. Do not roll back across an incompatible migration without restoring the DB.

## 9. Scaling notes

Single replica is assumed. For multiple replicas:

- Disable `StaleStateRecovery` (or make it lease-aware).
- Replace the in-process `activeDocuments` set with DB row locks or a queue.
- Replace in-memory rate limiting with Redis/gateway.
- Ensure SSE load balancing supports long-lived connections and no response buffering.
- Ollama can be shared, but size it for concurrent generation.
- Use a separate worker deployment for ingestion if CPU/latency contention appears.

## 10. Troubleshooting

| Symptom | Check | Fix |
| --- | --- | --- |
| App exits on startup | `docker compose logs server`; Flyway/Hibernate schema validation | ensure `CREATE EXTENSION vector/pg_trgm`; run migrations on an empty DB |
| 401 on admin | token expired / JWT secret changed | log in again |
| 403 `ORIGIN_NOT_ALLOWED` | tenant `allowedOrigins` | add exact origin, save settings |
| 429 `RATE_LIMITED` | burst | wait; tune or use gateway limit |
| SSE tokens arrive at once | proxy buffering/gzip | see Nginx config |
| Learning fails with "未提取到文本" | scanned PDF | OCR pipeline needed |
| `embedding IS NULL` | Ollama/model not ready at learn time | wait for model, re-learn |
| Chat answer says "not found" | no chunks / retrieval failed | check docs READY, `embedding` count, query |
| MinIO upload 500 | bucket/endpoint/credentials | check server logs and MinIO health |
| CORS preflight 403 | origin check | exact scheme/host/port |
| Public config 404 | key rotated/wrong | copy current key |

## 11. Support bundle

When asking for help, collect (after redacting secrets and customer data):

```bash
docker compose ps
docker compose logs --tail=500 server
docker compose logs --tail=200 ollama-init
curl -s http://localhost:8080/actuator/health
psql ... -c "select id,status,total,processed,failed,created_at from ingestion_jobs order by created_at desc limit 5;"
```

Do not include `.env`, JWT tokens, raw customer documents, or full prompts.
