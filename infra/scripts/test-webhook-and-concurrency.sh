#!/usr/bin/env bash
# Exercise the real payment webhook signature and the atomic stock reservation.
#
# Usage:
#   ./test-webhook-and-concurrency.sh [orderId]
#
# - With an orderId, looks up its payment in PostgreSQL and delivers a webhook.
#   In payment mode "mercadopago" it signs the Mercado Pago manifest with
#   MP_WEBHOOK_SECRET. In the default "mock" mode it uses the dev simulator,
#   which approves the mock Pix and signs the webhook internally.
# - Always creates a fresh isolated "concurrency-check-*" event with a lot of
#   2 tickets and fires 15 simultaneous reservations for 1 ticket each.
#
# Optional environment:
#   API_BASE_URL          default: http://localhost:${BACKEND_PORT:-8081}/api/v1
#                         (hit the published backend port directly so each fake
#                         X-Forwarded-For reaches the rate limiter unchanged;
#                         override with the Caddy URL if desired)
#   CONCURRENCY_STOCK     default: 2
#   CONCURRENCY_REQUESTS  default: 15
#   CONCURRENCY_EVENT_SLUG default: concurrency-check-<epoch>-<pid>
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

new_uuid() {
  if command -v uuidgen >/dev/null 2>&1; then
    uuidgen | tr '[:upper:]' '[:lower:]'
  elif [[ -r /proc/sys/kernel/random/uuid ]]; then
    cat /proc/sys/kernel/random/uuid
  else
    openssl rand -hex 16 | sed -E 's/(.{8})(.{4})(.{4})(.{4})(.{12})/\1-\2-\3-\4-\5/'
  fi
}

POSTGRES_SERVICE="${POSTGRES_SERVICE:-postgres}"
POSTGRES_DB="${POSTGRES_DB:-fasttique}"
POSTGRES_USER="${POSTGRES_USER:-fasttique}"
API_BASE_URL="${API_BASE_URL:-http://localhost:${BACKEND_PORT:-8081}/api/v1}"
PAYMENT_MODE="${PAYMENT_MODE:-mock}"
ORDER_ID="${ORDER_ID:-${1:-}}"

# Each run uses a fresh event/lot so append-only webhook logs never block a rerun.
CONCURRENCY_EVENT_SLUG="${CONCURRENCY_EVENT_SLUG:-concurrency-check-$(date +%s)-$$}"
CONCURRENCY_STOCK="${CONCURRENCY_STOCK:-2}"
CONCURRENCY_REQUESTS="${CONCURRENCY_REQUESTS:-15}"
CONCURRENCY_ORG_ID="${CONCURRENCY_ORG_ID:-f0000000-0000-4000-8000-000000000001}"
CONCURRENCY_EVENT_ID="${CONCURRENCY_EVENT_ID:-$(new_uuid)}"
CONCURRENCY_LOT_ID="${CONCURRENCY_LOT_ID:-$(new_uuid)}"

for value in "${CONCURRENCY_STOCK}" "${CONCURRENCY_REQUESTS}"; do
  if ! [[ "${value}" =~ ^[1-9][0-9]*$ ]]; then
    echo "error: CONCURRENCY_STOCK and CONCURRENCY_REQUESTS must be positive integers" >&2
    exit 1
  fi
done

if ! docker compose ps --status running --services 2>/dev/null | grep -qx "${POSTGRES_SERVICE}"; then
  echo "error: service '${POSTGRES_SERVICE}' is not running; start the stack first" >&2
  exit 1
fi

psql_scalar() {
  docker compose exec -T "${POSTGRES_SERVICE}" \
    psql -v ON_ERROR_STOP=1 -tA -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" -c "$1"
}

psql_stdin() {
  docker compose exec -T "${POSTGRES_SERVICE}" \
    psql -v ON_ERROR_STOP=1 -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" "$@"
}

generate_cpf() {
  local seed="$1" base sum digit i value remainder d1 d2
  base="$(printf '%09d' $(( (seed * 2654435761) % 1000000000 )))"

  sum=0
  for i in $(seq 1 9); do
    digit="${base:$((i - 1)):1}"
    sum=$(( sum + digit * (11 - i) ))
  done
  remainder=$(( (sum * 10) % 11 ))
  [[ "${remainder}" -eq 10 ]] && remainder=0
  d1="${remainder}"

  value="${base}${d1}"
  sum=0
  for i in $(seq 1 10); do
    digit="${value:$((i - 1)):1}"
    sum=$(( sum + digit * (12 - i) ))
  done
  remainder=$(( (sum * 10) % 11 ))
  [[ "${remainder}" -eq 10 ]] && remainder=0
  d2="${remainder}"

  echo "${value}${d2}"
}

echo "==> API: ${API_BASE_URL}"

if [[ -n "${ORDER_ID}" ]]; then
  if ! [[ "${ORDER_ID}" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$ ]]; then
    echo "error: orderId must be a UUID" >&2
    exit 1
  fi

  order_row="$(psql_scalar "SELECT COALESCE(gateway_payment_id, '') || '|' || COALESCE(access_token, '') || '|' || status FROM orders WHERE id = '${ORDER_ID}'")"
  if [[ -z "${order_row}" ]]; then
    echo "error: order ${ORDER_ID} not found in the database" >&2
    exit 1
  fi

  IFS='|' read -r gateway_payment_id access_token order_status <<< "${order_row}"
  if [[ -z "${gateway_payment_id}" ]]; then
    echo "error: order ${ORDER_ID} has no gateway_payment_id yet" >&2
    exit 1
  fi

  echo "==> Delivering webhook for order ${ORDER_ID} (payment ${gateway_payment_id}, status ${order_status}, mode ${PAYMENT_MODE})"

  if [[ "${PAYMENT_MODE}" == "mercadopago" ]]; then
    : "${MP_WEBHOOK_SECRET:?MP_WEBHOOK_SECRET must be set in infra/.env}"

    ts="$(date +%s)"
    request_id="$(new_uuid)"
    manifest="id:${gateway_payment_id};request-id:${request_id};ts:${ts};"
    signature="$(printf '%s' "${manifest}" | openssl dgst -sha256 -hmac "${MP_WEBHOOK_SECRET}" | awk '{print $NF}')"
    webhook_body="$(printf '{"action":"payment.updated","type":"payment","data":{"id":"%s"}}' "${gateway_payment_id}")"

    webhook_response="$(curl -sS -w '\n%{http_code}' \
      -X POST "${API_BASE_URL}/webhooks/mercadopago?data.id=${gateway_payment_id}&type=payment" \
      -H 'Content-Type: application/json' \
      -H "X-Signature: ts=${ts},v1=${signature}" \
      -H "X-Request-Id: ${request_id}" \
      --data "${webhook_body}")"
  else
    if [[ -z "${access_token}" ]]; then
      echo "error: order ${ORDER_ID} has no access_token for the mock simulator" >&2
      exit 1
    fi
    webhook_response="$(curl -sS -w '\n%{http_code}' \
      -X POST "${API_BASE_URL}/public/dev/orders/${access_token}/pay" \
      -H 'Content-Type: application/json')"
  fi

  webhook_http_code="${webhook_response##*$'\n'}"
  webhook_response_body="${webhook_response%$'\n'*}"
  echo "    HTTP ${webhook_http_code}: ${webhook_response_body}"

  if [[ "${webhook_http_code}" != "200" ]]; then
    echo "error: webhook delivery failed (valid signature expected to return 200)" >&2
    exit 1
  fi

  webhook_result="$(printf '%s' "${webhook_response_body}" | sed -n 's/.*"result":"\([^"]*\)".*/\1/p')"
  if [[ "${webhook_result}" == "PROCESSED" || "${webhook_result}" == "DUPLICATE" ]]; then
    echo "==> Webhook accepted (result=${webhook_result})"
  else
    echo "error: webhook accepted the signature but returned result=${webhook_result:-unknown}" >&2
    exit 1
  fi
else
  echo "==> No orderId provided; skipping webhook simulation (usage: $0 <orderId>)"
fi

echo "==> Preparing isolated concurrency fixture '${CONCURRENCY_EVENT_SLUG}' (stock ${CONCURRENCY_STOCK})"
psql_stdin >/dev/null <<SQL
BEGIN;

INSERT INTO organizations (id, name, contact_email, gateway)
VALUES ('${CONCURRENCY_ORG_ID}', 'FastTique Concurrency Check', 'concurrency@fasttique.test', 'MERCADO_PAGO')
ON CONFLICT (id) DO UPDATE
SET name = EXCLUDED.name,
    contact_email = EXCLUDED.contact_email,
    gateway = EXCLUDED.gateway;

INSERT INTO events (
    id, organization_id, slug, title, venue_name, city, starts_at, status,
    sales_opens_at, max_tickets_per_order, hold_seconds
)
VALUES (
    '${CONCURRENCY_EVENT_ID}', '${CONCURRENCY_ORG_ID}', '${CONCURRENCY_EVENT_SLUG}',
    'FastTique Concurrency Check', 'Local', 'Local',
    now() + interval '1 day', 'PUBLISHED', now() - interval '1 hour', 6, 600
)
ON CONFLICT (id) DO UPDATE
SET organization_id = EXCLUDED.organization_id,
    slug = EXCLUDED.slug,
    status = 'PUBLISHED',
    sales_opens_at = now() - interval '1 hour',
    starts_at = now() + interval '1 day',
    max_tickets_per_order = 6,
    hold_seconds = 600;

INSERT INTO ticket_lots (
    id, organization_id, event_id, name, sequence_order,
    price_cents, capacity, available_stock
)
VALUES (
    '${CONCURRENCY_LOT_ID}', '${CONCURRENCY_ORG_ID}', '${CONCURRENCY_EVENT_ID}',
    'Lote concorrência', 1, 5000, ${CONCURRENCY_STOCK}, ${CONCURRENCY_STOCK}
);

COMMIT;
SQL

tmpdir="$(mktemp -d)"
cleanup() {
  rm -rf -- "${tmpdir}"
}
trap cleanup EXIT

echo "==> Firing ${CONCURRENCY_REQUESTS} simultaneous reservations for 1 ticket"
for i in $(seq 1 "${CONCURRENCY_REQUESTS}"); do
  (
    cpf="$(generate_cpf "${i}")"
    idempotency_key="$(new_uuid)"
    email="concurrency-${i}-${idempotency_key}@fasttique.test"
    request_body="$(printf '{"quantity":1,"buyer":{"name":"Teste Concorrência %s","email":"%s","cpf":"%s"}}' "${i}" "${email}" "${cpf}")"

    http_code="$(curl -sS --max-time 30 -o "${tmpdir}/body.${i}" -w '%{http_code}' \
      -X POST "${API_BASE_URL}/public/events/${CONCURRENCY_EVENT_SLUG}/orders" \
      -H 'Content-Type: application/json' \
      -H "Idempotency-Key: ${idempotency_key}" \
      -H "X-Forwarded-For: 198.51.100.${i}" \
      --data "${request_body}" || echo '000')"
    printf '%s' "${http_code}" > "${tmpdir}/status.${i}"
  ) &
done
wait

created=0
conflicts=0
other=0
for i in $(seq 1 "${CONCURRENCY_REQUESTS}"); do
  http_code="$(cat "${tmpdir}/status.${i}")"
  case "${http_code}" in
    201)
      created=$((created + 1))
      ;;
    409)
      conflicts=$((conflicts + 1))
      ;;
    *)
      other=$((other + 1))
      echo "    unexpected HTTP ${http_code} for request ${i}: $(cat "${tmpdir}/body.${i}")" >&2
      ;;
  esac
done

expected_success="${CONCURRENCY_STOCK}"
if (( CONCURRENCY_REQUESTS < expected_success )); then
  expected_success="${CONCURRENCY_REQUESTS}"
fi
expected_conflicts=$(( CONCURRENCY_REQUESTS - expected_success ))

remaining_stock="$(psql_scalar "SELECT available_stock FROM ticket_lots WHERE event_id = '${CONCURRENCY_EVENT_ID}' ORDER BY sequence_order LIMIT 1")"
orders_created="$(psql_scalar "SELECT count(*) FROM orders WHERE event_id = '${CONCURRENCY_EVENT_ID}'")"
pending_orders="$(psql_scalar "SELECT count(*) FROM orders WHERE event_id = '${CONCURRENCY_EVENT_ID}' AND status = 'PENDING_PAYMENT'")"

echo "==> Results: ${created} created, ${conflicts} conflict/sold-out, ${other} other"
echo "==> Database: stock=${remaining_stock}, orders=${orders_created}, pending=${pending_orders}"

failed=0
if [[ "${created}" -ne "${expected_success}" ]]; then
  echo "error: expected ${expected_success} successful reservations, got ${created}" >&2
  failed=1
fi
if [[ "${conflicts}" -ne "${expected_conflicts}" ]]; then
  echo "error: expected ${expected_conflicts} conflict/sold-out responses, got ${conflicts}" >&2
  failed=1
fi
if [[ "${other}" -ne 0 ]]; then
  echo "error: ${other} request(s) failed with an unexpected status" >&2
  failed=1
fi
if [[ "${remaining_stock}" -ne 0 ]]; then
  echo "error: stock was not exhausted exactly (remaining=${remaining_stock})" >&2
  failed=1
fi
if [[ "${orders_created}" -ne "${expected_success}" ]] || [[ "${pending_orders}" -ne "${expected_success}" ]]; then
  echo "error: database order count does not match the successful reservations" >&2
  failed=1
fi

if [[ "${failed}" -ne 0 ]]; then
  exit 1
fi

echo "==> Concurrency check passed: stock never went below zero"
