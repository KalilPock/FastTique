#!/usr/bin/env bash
# Opens a public HTTPS tunnel to the local backend for the Mercado Pago Sandbox
# (T012). Updates MP_NOTIFICATION_URL / MP_OAUTH_REDIRECT_URI in infra/.env and
# recreates the backend container when it is running.
#
# Usage: bash infra/scripts/sandbox-tunnel.sh [start|stop]
# Env:   TUNNEL_PROVIDER=auto|cloudflared|ngrok   BACKEND_PORT=8081
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ENV_FILE="${INFRA_DIR}/.env"
STATE_DIR="${TMPDIR:-/tmp}/fasttique-t012"
PID_FILE="${STATE_DIR}/tunnel.pid"
LOG_FILE="${STATE_DIR}/tunnel.log"
URL_FILE="${STATE_DIR}/tunnel.url"
COMPOSE=(docker compose -f "${INFRA_DIR}/docker-compose.yml" -f "${INFRA_DIR}/docker-compose.dev.yml")

mkdir -p "${STATE_DIR}"

if [[ -f "${ENV_FILE}" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "${ENV_FILE}"
  set +a
fi

PORT="${BACKEND_PORT:-8081}"

stop_tunnel() {
  if [[ -f "${PID_FILE}" ]]; then
    local pid
    pid="$(cat "${PID_FILE}")"
    if kill -0 "${pid}" 2>/dev/null; then
      kill "${pid}" 2>/dev/null || true
      echo "==> Tunnel stopped (pid ${pid})."
    fi
    rm -f "${PID_FILE}" "${URL_FILE}"
  else
    echo "==> No tunnel PID recorded."
  fi
}

if [[ "${1:-start}" == "stop" ]]; then
  stop_tunnel
  exit 0
fi

if [[ "${1:-start}" != "start" ]]; then
  echo "usage: $0 [start|stop]" >&2
  exit 2
fi

stop_tunnel

provider="${TUNNEL_PROVIDER:-auto}"
if [[ "${provider}" == "auto" ]]; then
  if command -v cloudflared >/dev/null 2>&1; then
    provider="cloudflared"
  elif command -v ngrok >/dev/null 2>&1; then
    provider="ngrok"
  else
    cat >&2 <<'EOF'
error: install cloudflared or ngrok first.
  Fedora/Nobara: sudo dnf install cloudflared   (or download from Cloudflare)
  ngrok:         https://ngrok.com/download + ngrok config add-authtoken <token>
EOF
    exit 1
  fi
fi

: > "${LOG_FILE}"

case "${provider}" in
  cloudflared)
    if ! command -v cloudflared >/dev/null 2>&1; then
      echo "error: cloudflared not found" >&2
      exit 1
    fi
    nohup cloudflared tunnel --no-autoupdate --url "http://localhost:${PORT}" \
      >"${LOG_FILE}" 2>&1 </dev/null &
    echo $! > "${PID_FILE}"
    public_url=""
    for _ in $(seq 1 30); do
      public_url="$(grep -Eo 'https://[a-z0-9-]+\.trycloudflare\.com' "${LOG_FILE}" \
        | grep -v '^https://api\.trycloudflare\.com$' | head -n1 || true)"
      [[ -n "${public_url}" ]] && break
      kill -0 "$(cat "${PID_FILE}")" 2>/dev/null || break
      sleep 1
    done
    ;;
  ngrok)
    if ! command -v ngrok >/dev/null 2>&1; then
      echo "error: ngrok not found" >&2
      exit 1
    fi
    if ! curl -sf http://127.0.0.1:4040/api/tunnels >/dev/null 2>&1; then
      nohup ngrok http "${PORT}" --log=stdout >"${LOG_FILE}" 2>&1 </dev/null &
      echo $! > "${PID_FILE}"
    fi
    public_url=""
    for _ in $(seq 1 30); do
      public_url="$(curl -sf http://127.0.0.1:4040/api/tunnels 2>/dev/null \
        | python3 -c 'import json,sys; d=json.load(sys.stdin); print(next((t["public_url"] for t in d.get("tunnels", []) if t["public_url"].startswith("https://")), ""))' \
        || true)"
      [[ -n "${public_url}" ]] && break
      sleep 1
    done
    ;;
  *)
    echo "error: unknown TUNNEL_PROVIDER=${provider}" >&2
    exit 1
    ;;
esac

if [[ -z "${public_url}" ]]; then
  echo "error: could not obtain a public HTTPS URL; see ${LOG_FILE}" >&2
  tail -n 5 "${LOG_FILE}" >&2 || true
  stop_tunnel
  exit 1
fi

public_url="${public_url%/}"
printf '%s\n' "${public_url}" > "${URL_FILE}"

python3 - "${ENV_FILE}" "${public_url}" <<'PY'
import pathlib
import sys

env_path = pathlib.Path(sys.argv[1])
base = sys.argv[2].rstrip("/")
updates = {
    "MP_NOTIFICATION_URL": f"{base}/api/v1/webhooks/mercadopago",
    "MP_OAUTH_REDIRECT_URI": f"{base}/api/v1/payment/oauth/callback",
}

lines = env_path.read_text().splitlines() if env_path.exists() else []
for key, value in updates.items():
    prefix = f"{key}="
    for index, line in enumerate(lines):
        if line.startswith(prefix):
            lines[index] = f"{prefix}{value}"
            break
    else:
        lines.append(f"{prefix}{value}")

env_path.write_text("\n".join(lines) + "\n")
PY

echo "==> Public URL: ${public_url}"
echo "    MP_NOTIFICATION_URL=${public_url}/api/v1/webhooks/mercadopago"
echo "    MP_OAUTH_REDIRECT_URI=${public_url}/api/v1/payment/oauth/callback"

if "${COMPOSE[@]}" ps --status running --services 2>/dev/null | grep -qx backend; then
  echo "==> Recreating backend to load the new URLs"
  "${COMPOSE[@]}" up -d --force-recreate backend
else
  echo "==> Backend not running; start it with:"
  echo "    docker compose -f infra/docker-compose.yml -f infra/docker-compose.dev.yml up -d postgres backend"
fi

echo "==> Stop the tunnel with: bash infra/scripts/sandbox-tunnel.sh stop"
