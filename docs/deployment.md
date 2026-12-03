# Deployment and operations

## 1. One-click Compose

From the repository root:

```bash
cp .env.example .env
# edit secrets
docker compose up -d --build
```

Windows:

```powershell
.\start.cmd
# or: powershell -NoProfile -ExecutionPolicy Bypass -File .\start.ps1
```

The stack:

| Service | Image | Purpose | Published port |
| --- | --- | --- | --- |
| `db` | `pgvector/pgvector:pg16` | PostgreSQL + pgvector + pg_trgm | internal |
| `minio` | `pgsty/silo` | S3-compatible object storage (MinIO-compatible fork) | 9000/9001 (restrict in prod) |
| `ollama` | `ollama/ollama` | local model server | internal (not published) |
| `ollama-init` | `ollama/ollama` | pulls models once | none |
| `server` | built from `server/Dockerfile` | Spring Boot app + admin + widget | 8080 |

> Ollama is not published to the host by default. A native Ollama installation
> usually occupies `11434`, so publishing the container on the same port makes
> Compose fail. The server reaches Ollama over the internal network. Use
> `docker-compose.dev.yml` (port 11435) if you need host access.

Volumes: `pg_data`, `minio_data`, `ollama_data`. Removing them deletes all data.

## 1.1 When Docker Hub is unreachable

Some corporate networks cannot reach `registry-1.docker.io`, which makes the
`server` build fail while resolving `maven:3.9.9-eclipse-temurin-17` or
`eclipse-temurin:17-jre-alpine`. Two supported workarounds:

**A. Configure a registry mirror** in Docker Desktop → Settings → Docker Engine:

```json
{
  "registry-mirrors": ["https://dockerproxy.com", "https://docker.m.daocloud.io"]
}
```

Restart Docker, then `docker compose up -d --build` again. Use a mirror you
trust; a mirror sees the image names you pull.

**B. Run the server on the host** (no `server` image needed) and keep the
dependencies in Docker:

```powershell
.\dev.ps1
```

`dev.ps1` starts `db`/`minio`/`ollama` with the development override, loads
`.env`, maps `MINIO_ROOT_*` to `MINIO_*`, and runs `java -jar`. Manual equivalent:

```bash
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db minio ollama ollama-init
cd server
mvn -DskipTests package
DB_URL=jdbc:postgresql://localhost:15432/chatbetter \
AI_BASE_URL=http://127.0.0.1:11435/v1 \
MINIO_ENDPOINT=http://localhost:9000 \
MINIO_ACCESS_KEY=... MINIO_SECRET_KEY=... \
java -jar target/chat-better-server.jar
```

On Windows PowerShell:

```powershell
.\start.ps1            # first run generates .env
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db minio ollama ollama-init
cd server
mvn -DskipTests package
# then load .env into the process environment and run java -jar (see README 本地开发)
```

The development override publishes PostgreSQL on `127.0.0.1:15432` and Ollama on
`127.0.0.1:11435`, avoiding the host's native PostgreSQL (5432) and Ollama
(11434) installations.


> **Object storage note (2026):** MinIO withdrew its official community Docker images from Docker Hub. The Compose file uses [`pgsty/silo`](https://github.com/pgsty/silo), a maintained drop-in MinIO fork with the same S3 API, `MINIO_ROOT_*` environment variables, `/data` volume and console port. The Java code uses the MinIO SDK and does not care which compatible endpoint you use. You can replace the service with any S3-compatible endpoint by changing `MINIO_ENDPOINT`, credentials and bucket; no code change is needed.

## 2. Production topology

Put a TLS reverse proxy in front of port 8080 and stop publishing MinIO/Ollama/db:

```yaml
# docker-compose.override.yml (example)
services:
  minio:
    ports: []
  ollama:
    ports: []
  server:
    ports:
      - "127.0.0.1:8080:8080"
```

Then expose only 443 from Nginx/Caddy/Traefik. The public API and admin console are same-origin, so no extra CORS config is needed for the admin SPA.

### Nginx (SSE-safe)

```nginx
server {
    listen 443 ssl http2;
    server_name chat.example.com;

    ssl_certificate     /etc/letsencrypt/live/chat.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/chat.example.com/privkey.pem;

    # Matches Spring multipart max request size (120 MB)
    client_max_body_size 120m;

    # Public chat: never buffer SSE
    location /api/v1/public/embed/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header Connection "";
        proxy_buffering off;
        proxy_cache off;
        gzip off;
        proxy_read_timeout 300s;
        proxy_send_timeout 300s;
        chunked_transfer_encoding on;
    }

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_read_timeout 120s;
    }
}
```

Spring's compression is intentionally **not** enabled for `text/event-stream`; Nginx must also disable gzip/buffering for that path.

## 3. Environment

Copy `.env.example` to `.env`. At minimum change:

```dotenv
DB_PASSWORD=...
MINIO_ROOT_PASSWORD=...
JWT_SECRET=...            # >= 32 random bytes
SEED_ADMIN_PASSWORD=...
EMBED_ORIGIN_ENFORCEMENT=true
```

Optional:

```dotenv
# Enable server-side tenant provisioning
PLATFORM_ADMIN_KEY=<long random>

# Disable local AI (lexical fallback only)
AI_ENABLED=false

# Use a cloud OpenAI-compatible endpoint
AI_BASE_URL=https://api.example.com/v1
AI_API_KEY=...
AI_CHAT_MODEL=...
AI_EMBEDDING_MODEL=...
AI_EMBEDDING_DIMENSION=1024
```

If `AI_EMBEDDING_DIMENSION` changes, migrate the `vector(1024)` column and re-learn all documents.

## 4. Resource sizing

| Deployment | CPU | RAM | Disk | Notes |
| --- | --- | --- | --- | --- |
| Demo / dev | 2 vCPU | 6-8 GB | 10 GB | 1.5B chat + bge-m3, CPU inference |
| Small production | 4 vCPU | 12-16 GB | 50 GB+ | add swap, monitor p95 chat latency |
| GPU | 4 vCPU + 8 GB VRAM | 16 GB | 100 GB+ | Ollama GPU overlay, much faster |

`JAVA_OPTS` defaults to `-XX:MaxRAMPercentage=75 -XX:+UseG1GC`. Leave headroom for Ollama and PostgreSQL on the same host.

`bge-m3` is a relatively heavy embedding model. For tiny machines, consider a smaller embedding model (for example `nomic-embed-text`, 768 dims) with the schema migration and a quality check.

## 5. GPU (optional)

```yaml
# docker-compose.gpu.yml
services:
  ollama:
    deploy:
      resources:
        reservations:
          devices:
            - driver: nvidia
              count: all
              capabilities: [gpu]
```

Run:

```bash
docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d
```

Requires NVIDIA Container Toolkit. Without a GPU, Ollama runs CPU inference; the 1.5B model is usable but slower.

## 6. Air-gapped / offline installation

On a connected machine:

```bash
docker compose pull
docker save pgvector/pgvector:pg16 pgsty/silo:RELEASE.2026-11-12T00-00-00Z \
  ollama/ollama:latest -o chatbetter-images.tar
# Also export the built server image
docker save chat-better-ng-server -o chatbetter-server.tar
```

Model weights:

```bash
docker compose up -d ollama
docker compose exec ollama ollama pull qwen2.5:1.5b-instruct
docker compose exec ollama ollama pull bge-m3
# Commit/export the ollama_data volume, or copy /root/.ollama/models
```

On the target host, load images, restore the model volume, then `docker compose up -d --no-build`. Adjust `.env` for offline/no AI if needed.

## 7. Native installation (without Docker)

Prerequisites: Java 17, PostgreSQL 16 with `vector` + `pg_trgm`, an S3-compatible store such as Silo/MinIO (or `STORAGE_TYPE=local`), Ollama.

```bash
# 1. Database
psql -U postgres -c "CREATE DATABASE chatbetter;"
psql -U postgres -c "CREATE USER chatbetter WITH PASSWORD '...';"
psql -U postgres -c "GRANT ALL PRIVILEGES ON DATABASE chatbetter TO chatbetter;"
# connect to chatbetter and run:
#   CREATE EXTENSION vector;
#   CREATE EXTENSION pg_trgm;

# 2. Backend
cd server
export DB_URL='jdbc:postgresql://localhost:5432/chatbetter'
export DB_USER=chatbetter
export DB_PASSWORD='...'
export JWT_SECRET="$(openssl rand -hex 32)"
export AI_BASE_URL='http://localhost:11434/v1'
./mvnw spring-boot:run

# 3. Models
ollama pull qwen2.5:1.5b-instruct
ollama pull bge-m3
```

Use `STORAGE_TYPE=local` and `LOCAL_STORAGE_DIR=./data/uploads` if S3-compatible storage is not available. Local storage is for development/single-node only; back it up separately.

## 8. Startup order and readiness

1. PostgreSQL becomes healthy.
2. Object storage becomes reachable; the server retries bucket creation for up to 60 seconds.
3. Flyway applies migrations; the app starts.
4. Demo seeding creates tenant/user if missing.
5. `StaleStateRecovery` marks interrupted jobs/docs as failed.
6. `ollama-init` pulls models (may still be running after the app is healthy).

The app's `/actuator/health` does not currently fail when Ollama is down, because the product can degrade to lexical retrieval. Monitor `ollama-init` logs and test a chat after model download.

## 9. Upgrade

```bash
# backup first
docker compose exec -T db pg_dump -U chatbetter chatbetter > backup.sql
docker compose exec -T minio mc mirror /data /backup/minio  # or host volume copy

docker compose build --pull server
docker compose up -d server
docker compose logs -f server
```

Flyway migrations are forward-only. Never edit an applied migration; add `V2__...sql`.

## 10. Backups and restore

See [operations.md](operations.md) for commands and restore order.

## 11. Reverse proxy FAQ

**SSE arrives all at once.** `proxy_buffering` is on, or gzip is compressing `text/event-stream`, or a CDN is buffering the response. Disable both for the public chat path.

**413 on upload.** Nginx `client_max_body_size` is lower than Spring's limit, or the reverse proxy limits request body. Both are 120 MB in this repo.

**CORS errors.** The tenant's `allowedOrigins` must include the exact scheme + host + port of the page embedding the widget. `https://example.com` and `https://www.example.com` are different origins.

**Widget loads but config 404.** Wrong public key or a rotated key. Copy the current key from settings.

**Admin page 404 after direct URL.** The admin uses hash routes; use `/admin/#/documents`, not `/admin/documents`.
