#!/usr/bin/env bash
# Backup the Dockerized PostgreSQL from the FastTique local/production stack.
# Usage: ./backup-db.sh
# Optional environment:
#   POSTGRES_SERVICE (default: postgres)
#   POSTGRES_DB / POSTGRES_USER (defaults: fasttique)
#   BACKUP_DIR (default: infra/backups)
#   BACKUP_KEEP (default: 14)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

cd "${INFRA_DIR}"

if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

POSTGRES_SERVICE="${POSTGRES_SERVICE:-postgres}"
POSTGRES_DB="${POSTGRES_DB:-fasttique}"
POSTGRES_USER="${POSTGRES_USER:-fasttique}"
BACKUP_DIR="${BACKUP_DIR:-${INFRA_DIR}/backups}"
BACKUP_KEEP="${BACKUP_KEEP:-14}"
BACKUP_PREFIX="${BACKUP_PREFIX:-fasttique}"

if ! [[ "${BACKUP_KEEP}" =~ ^[1-9][0-9]*$ ]]; then
  echo "error: BACKUP_KEEP must be a positive integer" >&2
  exit 1
fi

if ! docker compose ps --status running --services 2>/dev/null | grep -qx "${POSTGRES_SERVICE}"; then
  echo "error: service '${POSTGRES_SERVICE}' is not running; start the stack with 'docker compose up -d'" >&2
  exit 1
fi

mkdir -p "${BACKUP_DIR}"
chmod 700 "${BACKUP_DIR}"

timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
backup_file="${BACKUP_DIR}/${BACKUP_PREFIX}-${timestamp}.sql.gz"
tmp_file="${backup_file}.tmp"

cleanup() {
  rm -f -- "${tmp_file}"
}
trap cleanup EXIT

echo "==> Dumping database '${POSTGRES_DB}' from service '${POSTGRES_SERVICE}'"
if ! docker compose exec -T "${POSTGRES_SERVICE}" \
  pg_dump --no-owner --no-privileges --format=plain \
  -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" | gzip -9 > "${tmp_file}"; then
  echo "error: pg_dump failed" >&2
  exit 1
fi

if ! gzip -t "${tmp_file}"; then
  echo "error: generated backup is not a valid gzip file" >&2
  exit 1
fi

mv -- "${tmp_file}" "${backup_file}"
trap - EXIT
echo "==> Backup written to ${backup_file}"

# Rotation: keep only the newest ${BACKUP_KEEP} compressed dumps.
mapfile -t backups < <(
  find "${BACKUP_DIR}" -maxdepth 1 -type f -name "${BACKUP_PREFIX}-*.sql.gz" \
    -printf '%T@ %p\n' | sort -rn | cut -d' ' -f2-
)

if (( ${#backups[@]} > BACKUP_KEEP )); then
  for old_backup in "${backups[@]:BACKUP_KEEP}"; do
    rm -f -- "${old_backup}"
    echo "==> Removed old backup ${old_backup}"
  done
fi

echo "==> Keeping the last ${BACKUP_KEEP} backup(s)"
