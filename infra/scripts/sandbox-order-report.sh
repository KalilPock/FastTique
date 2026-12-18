#!/usr/bin/env bash
# Prints a sanitized Mercado Pago Sandbox report for one order (T012 evidence).
#
# Usage:
#   bash infra/scripts/sandbox-order-report.sh [orderId|accessToken]
#   bash infra/scripts/sandbox-order-report.sh --pending
#
# Requires the PostgreSQL container from the local stack to be running.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

if [[ -f "${INFRA_DIR}/.env" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "${INFRA_DIR}/.env"
  set +a
fi

POSTGRES_SERVICE="${POSTGRES_SERVICE:-postgres}"
POSTGRES_DB="${POSTGRES_DB:-fasttique}"
POSTGRES_USER="${POSTGRES_USER:-fasttique}"

if ! docker compose -f "${INFRA_DIR}/docker-compose.yml" ps --status running --services 2>/dev/null \
    | grep -qx "${POSTGRES_SERVICE}"; then
  echo "error: PostgreSQL service is not running; start the stack first" >&2
  exit 1
fi

psql() {
  docker compose -f "${INFRA_DIR}/docker-compose.yml" exec -T "${POSTGRES_SERVICE}" \
    psql -v ON_ERROR_STOP=1 -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" "$@"
}

if [[ "${1:-}" == "--pending" ]]; then
  psql -P pager=off -c "
    select o.id, o.status, coalesce(o.gateway_payment_id, '-') as payment_id,
           regexp_replace(o.buyer_email, '(^.).*(@.*$)', '\1***\2') as buyer_email_masked,
           o.total_charged_cents, o.created_at
      from orders o
     where o.status in ('PENDING_PAYMENT', 'PAID_LATE', 'REFUNDED')
     order by o.created_at desc
     limit 20;"
  exit 0
fi

key="${1:-}"
if [[ -z "${key}" ]]; then
  key="$(psql -tA -c "select id from orders order by created_at desc limit 1")"
  if [[ -z "${key}" ]]; then
    echo "error: no orders found" >&2
    exit 1
  fi
fi

report="$(psql -tA -v key="${key}" <<'SQL'
  select json_build_object(
           'order_id', o.id,
           'status', o.status,
           'gateway', o.gateway,
           'gateway_payment_id', o.gateway_payment_id,
           'quantity', o.quantity,
           'total_charged_cents', o.total_charged_cents,
           'platform_fee_cents', o.platform_fee_cents,
           'gateway_fee_cents', o.gateway_fee_cents,
           'organizer_net_cents', o.organizer_net_cents,
           'email_status', o.email_status,
           'email_attempts', o.email_attempts,
           'tickets', (select count(*) from tickets t where t.order_id = o.id),
           'tickets_valid', (select count(*) from tickets t where t.order_id = o.id and t.status = 'VALID'),
           'tickets_checked_in', (select count(*) from tickets t where t.order_id = o.id and t.status = 'CHECKED_IN'),
           'webhook_logs', (select count(*) from webhook_logs w where w.order_id = o.id),
           'webhook_statuses', (select coalesce(json_agg(w.processing_status order by w.id), '[]'::json)
                                  from webhook_logs w where w.order_id = o.id),
           'paid_at', o.paid_at,
           'created_at', o.created_at
         )::text
    from orders o
   where o.id::text = :'key' or o.access_token = :'key'
   order by o.created_at desc
   limit 1;
SQL
)"

if [[ -z "${report}" ]]; then
  echo "error: order not found for '${key}'" >&2
  exit 1
fi

printf '%s\n' "${report}" | python3 -m json.tool
