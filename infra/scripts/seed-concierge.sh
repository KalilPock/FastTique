#!/usr/bin/env bash
# Concierge onboarding skeleton for the pilot (Festival Favo Sonoro).
# Creates the organization, event, ticket lots, users and split credentials.
# Requires DB_URL exported (see infra/.env.example) and a psql 16 client.
set -euo pipefail

: "${DB_URL:?DB_URL must be exported}"

if [[ -z "${ORGANIZER_EMAIL:-}" || -z "${ORGANIZER_PASSWORD_HASH:-}" ]]; then
  echo "warning: ORGANIZER_EMAIL / ORGANIZER_PASSWORD_HASH not set; using placeholders" >&2
fi

ORGANIZER_EMAIL="${ORGANIZER_EMAIL:-produtor@favo-sonoro.test}"
ORGANIZER_PASSWORD_HASH="${ORGANIZER_PASSWORD_HASH:-CHANGE_ME_BCRYPT_HASH}"
EVENT_SLUG="${EVENT_SLUG:-favo-sonoro}"

echo "==> Seeding concierge data for event '${EVENT_SLUG}'"

# NOTE: table/column names follow specs/001-mvp-fasttique-pix/data-model.md.
# The statements below are intentionally idempotent and must be reviewed once
# the Phase 2 migrations (V1__schema.sql) are implemented.
psql "${DB_URL}" -v ON_ERROR_STOP=1 <<SQL
BEGIN;

INSERT INTO organizations (name, document, document_type, fee_percent_bps, fee_pass_to_buyer)
VALUES ('Favo Sonoro Produções', '00000000000000', 'CNPJ', 500, false)
ON CONFLICT DO NOTHING;

INSERT INTO users (organization_id, name, email, password_hash, role)
SELECT id, 'Produtor Favo Sonoro', '${ORGANIZER_EMAIL}', '${ORGANIZER_PASSWORD_HASH}', 'ORGANIZER'
FROM organizations
WHERE name = 'Favo Sonoro Produções'
ON CONFLICT DO NOTHING;

INSERT INTO events (organization_id, name, slug, venue, starts_at, status, max_tickets_per_order, hold_seconds)
SELECT id, 'Festival Favo Sonoro', '${EVENT_SLUG}', 'Paranaguá - PR', now() + interval '60 days', 'PUBLISHED', 6, 600
FROM organizations
WHERE name = 'Favo Sonoro Produções'
ON CONFLICT DO NOTHING;

-- TODO(T009/T019): insert ticket lots and encrypted split credentials
-- (organizer Mercado Pago OAuth access/refresh tokens) once the schema and
-- CredentialCipher are available.

COMMIT;
SQL

echo "==> Concierge seed finished (review placeholders before production)"
