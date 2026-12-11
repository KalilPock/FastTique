#!/usr/bin/env bash
# Seeds a disposable event and runs a k6 load script against the local stack.
#
# Usage:
#   bash load/run-local.sh [load/checkout.js] [extra k6 args...]
#
# Env:
#   EVENT_SLUG  (default: load-<epoch>, a fresh event per run)
#   CAPACITY    (default: 100000 tickets)
#   BASE_URL    (default: http://localhost:${BACKEND_PORT:-8081}/api/v1)
#   TARGET_VUS  (default: 10)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
INFRA_DIR="${ROOT_DIR}/infra"

if [[ -f "${INFRA_DIR}/.env" ]]; then
  set -a
  # shellcheck disable=SC1091
  source "${INFRA_DIR}/.env"
  set +a
fi

POSTGRES_DB="${POSTGRES_DB:-fasttique}"
POSTGRES_USER="${POSTGRES_USER:-fasttique}"
BACKEND_PORT="${BACKEND_PORT:-8081}"
EVENT_SLUG="${EVENT_SLUG:-load-$(date +%s)}"
CAPACITY="${CAPACITY:-100000}"

if ! command -v k6 >/dev/null 2>&1; then
  cat >&2 <<'EOF'
error: k6 not found.
  Fedora/Nobara: sudo dnf install k6
  Other systems: https://grafana.com/docs/k6/latest/set-up/install-k6/
EOF
  exit 1
fi

if ! docker compose -f "${INFRA_DIR}/docker-compose.yml" ps --status running --services 2>/dev/null \
    | grep -qx postgres; then
  echo "error: PostgreSQL is not running; start the stack with bash infra/scripts/dev-up.sh" >&2
  exit 1
fi

docker compose -f "${INFRA_DIR}/docker-compose.yml" exec -T postgres \
  psql -v ON_ERROR_STOP=1 -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" \
  -v slug="${EVENT_SLUG}" -v capacity="${CAPACITY}" < "${SCRIPT_DIR}/seed-load.sql"

echo "==> Seeded event '${EVENT_SLUG}' with ${CAPACITY} tickets"

script="${1:-${SCRIPT_DIR}/checkout.js}"
if [[ $# -gt 0 ]]; then
  shift
fi

BASE_URL="${BASE_URL:-http://localhost:${BACKEND_PORT}/api/v1}" \
EVENT_SLUG="${EVENT_SLUG}" \
  k6 run "${script}" "$@"
