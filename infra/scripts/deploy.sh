#!/usr/bin/env bash
# FastTique backend deploy helper (OCI ARM64 via Docker Compose + Caddy).
# Usage: BACKEND_IMAGE=ghcr.io/<owner>/fasttique-backend:<tag> ./deploy.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

cd "${INFRA_DIR}"

if [[ ! -f .env ]]; then
  echo "error: ${INFRA_DIR}/.env not found (copy .env.example and fill it)" >&2
  exit 1
fi

if [[ -n "${BACKEND_IMAGE:-}" ]]; then
  export BACKEND_IMAGE
fi

if [[ -n "${BACKEND_IMAGE:-}" ]]; then
  echo "==> Pulling backend image"
  docker compose pull backend
else
  echo "==> Building backend image locally"
  docker compose build backend
fi

echo "==> Starting the stack"
docker compose up -d --remove-orphans

echo "==> Waiting for the health endpoint"
for attempt in $(seq 1 45); do
  if docker compose exec -T backend wget -qO- http://localhost:8080/actuator/health | grep -q '"status":"UP"'; then
    echo "==> Backend healthy"
    exit 0
  fi
  sleep 2
done

echo "error: backend did not become healthy in time" >&2
docker compose logs --tail=100 backend >&2
exit 1
