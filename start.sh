#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

if ! command -v docker >/dev/null 2>&1; then
  echo "Docker is required. Install Docker Engine/Desktop and try again." >&2
  exit 1
fi

random_hex() {
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex "$1"
  else
    head -c "$1" /dev/urandom | od -An -tx1 | tr -d ' \n'
  fi
}

if [ ! -f .env ]; then
  cp .env.example .env
  jwt="$(random_hex 32)"
  db="$(random_hex 18)"
  minio="$(random_hex 18)"
  sed -i.bak "s/^JWT_SECRET=.*/JWT_SECRET=${jwt}/" .env
  sed -i.bak "s/^DB_PASSWORD=.*/DB_PASSWORD=${db}/" .env
  sed -i.bak "s/^MINIO_ROOT_PASSWORD=.*/MINIO_ROOT_PASSWORD=${minio}/" .env
  rm -f .env.bak
  echo "Created .env with random database/MinIO/JWT secrets."
fi

echo "Building and starting chat-better-ng (first run downloads images and AI models)..."

# The server image is built from Docker Hub base images. Warn clearly when the
# registry is unreachable instead of failing with an opaque build error.
if ! docker image inspect chat-better-ng-server >/dev/null 2>&1; then
  code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 https://registry-1.docker.io/v2/ || true)"
  if [ "$code" != "401" ] && [ "$code" != "200" ]; then
    echo
    echo "Docker Hub (registry-1.docker.io) is not reachable from this machine." >&2
    echo "Either configure a registry mirror in /etc/docker/daemon.json, or run the server on the host:" >&2
    echo "  docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db minio ollama ollama-init" >&2
    echo "  cd server && mvn -DskipTests package && java -jar target/chat-better-server.jar" >&2
    echo "See docs/deployment.md section 1.1." >&2
    exit 1
  fi
fi

docker compose up -d --build

echo
echo "ChatBetter is starting."
echo "  Admin console : http://localhost:8080/admin/"
echo "  Widget demo   : http://localhost:8080/embed/demo.html"
echo "  API health    : http://localhost:8080/actuator/health"
echo "  MinIO console : http://localhost:9001"
echo
email="$(grep -E '^SEED_ADMIN_EMAIL=' .env | cut -d= -f2-)"
password="$(grep -E '^SEED_ADMIN_PASSWORD=' .env | cut -d= -f2-)"
echo "Demo login: tenant=demo email=${email} password=${password}"
echo "Change the password after first login and restrict allowed embed origins."
echo "AI models may still be downloading. Follow with: docker compose logs -f ollama-init"
