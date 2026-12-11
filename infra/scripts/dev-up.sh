#!/usr/bin/env bash
# One-command local environment: PostgreSQL + backend (mock Pix) + seed + Astro dev.
# Usage: bash infra/scripts/dev-up.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ROOT_DIR="$(cd "${INFRA_DIR}/.." && pwd)"
COMPOSE=(docker compose -f "${INFRA_DIR}/docker-compose.yml" -f "${INFRA_DIR}/docker-compose.dev.yml")

if [[ ! -f "${INFRA_DIR}/.env" ]]; then
  cp "${INFRA_DIR}/.env.example" "${INFRA_DIR}/.env"
  echo "==> Created infra/.env from .env.example (PAYMENT_MODE=mock)."
fi

if [[ ! -f "${ROOT_DIR}/frontend/.env" ]]; then
  cp "${ROOT_DIR}/frontend/.env.example" "${ROOT_DIR}/frontend/.env"
  echo "==> Created frontend/.env from .env.example."
fi

echo "==> Starting PostgreSQL and backend"
"${COMPOSE[@]}" up -d --wait postgres backend

echo "==> Applying idempotent dev seed"
"${COMPOSE[@]}" run --rm seed

if [[ ! -d "${ROOT_DIR}/frontend/node_modules" ]]; then
  echo "==> Installing frontend dependencies"
  (cd "${ROOT_DIR}/frontend" && npm ci)
fi

cat <<'EOF'

==> Ready
  Public event:  http://localhost:4321/e/favo-sonoro
  Organizer:     http://localhost:4321/entrar  (organizador@favo-sonoro.test / FastTique!2026)
  Door operator: http://localhost:4321/entrar  (portaria@favo-sonoro.test / FastTique!2026)
  API health:    http://localhost:8081/actuator/health

Approve a pending mock Pix:
  TOKEN=$(docker exec infra-postgres-1 psql -U fasttique -d fasttique -tAc \
    "select access_token from orders where status='PENDING_PAYMENT' order by created_at desc limit 1")
  curl -X POST "http://localhost:8081/api/v1/public/dev/orders/$TOKEN/pay"

Press Ctrl+C to stop the frontend. Stop the containers with:
  bash infra/scripts/dev-down.sh

EOF

exec npm --prefix "${ROOT_DIR}/frontend" run dev -- --port 4321
