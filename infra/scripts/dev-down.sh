#!/usr/bin/env bash
# Stops the local dev stack. Pass --wipe to also remove the database volume.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE=(docker compose -f "${INFRA_DIR}/docker-compose.yml" -f "${INFRA_DIR}/docker-compose.dev.yml")

if [[ "${1:-}" == "--wipe" ]]; then
  "${COMPOSE[@]}" down --remove-orphans --volumes
else
  "${COMPOSE[@]}" down --remove-orphans
fi
