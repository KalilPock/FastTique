#!/usr/bin/env bash
# Concierge onboarding skeleton for the pilot (Festival Favo Sonoro).
set -euo pipefail

: "${DB_URL:?DB_URL must be exported}"

ORGANIZER_EMAIL="${ORGANIZER_EMAIL:-organizador@favo-sonoro.test}"
GATE_EMAIL="${GATE_EMAIL:-portaria@favo-sonoro.test}"
ORGANIZER_PASSWORD="${ORGANIZER_PASSWORD:-FastTique!2026}"
GATE_PASSWORD="${GATE_PASSWORD:-FastTique!2026}"
EVENT_SLUG="${EVENT_SLUG:-favo-sonoro}"
PASSWORD_HASH='$2a$10$rvyj4v5EEi0oIj1agwBeYeMcLZkzDbVuI3mVmLNqpiiHEjvyirbFa'

psql "${DB_URL}" -v ON_ERROR_STOP=1 <<SQL
BEGIN;

INSERT INTO organizations (name, document_type, document_number, contact_email)
SELECT 'Favo Sonoro Produções', 'CNPJ', '00000000000000', 'contato@favo-sonoro.test'
WHERE NOT EXISTS (SELECT 1 FROM organizations WHERE name = 'Favo Sonoro Produções');

INSERT INTO users (organization_id, display_name, email, password_hash, role)
SELECT id, 'Produtor Favo Sonoro', '${ORGANIZER_EMAIL}', '${PASSWORD_HASH}', 'ORGANIZER'
FROM organizations
WHERE name = 'Favo Sonoro Produções'
ON CONFLICT (lower(email)) DO NOTHING;

INSERT INTO users (organization_id, display_name, email, password_hash, role)
SELECT id, 'Portaria Favo Sonoro', '${GATE_EMAIL}', '${PASSWORD_HASH}', 'DOOR_OPERATOR'
FROM organizations
WHERE name = 'Favo Sonoro Produções'
ON CONFLICT (lower(email)) DO NOTHING;

INSERT INTO events (organization_id, title, slug, venue_name, city, starts_at, status, max_tickets_per_order, hold_seconds)
SELECT id, 'Festival Favo Sonoro', '${EVENT_SLUG}', 'Paranaguá - PR', 'Paranaguá', now() + interval '60 days', 'PUBLISHED', 6, 600
FROM organizations
WHERE name = 'Favo Sonoro Produções'
ON CONFLICT (slug) DO NOTHING;

INSERT INTO ticket_lots (organization_id, event_id, name, sequence_order, price_cents, capacity, available_stock)
SELECT o.id, e.id, 'Lote 1', 1, 5000, 200, 200
FROM organizations o JOIN events e ON e.organization_id = o.id
WHERE o.name = 'Favo Sonoro Produções' AND e.slug = '${EVENT_SLUG}'
ON CONFLICT (event_id, sequence_order) DO NOTHING;

INSERT INTO ticket_lots (organization_id, event_id, name, sequence_order, price_cents, capacity, available_stock)
SELECT o.id, e.id, 'Lote 2', 2, 6000, 200, 200
FROM organizations o JOIN events e ON e.organization_id = o.id
WHERE o.name = 'Favo Sonoro Produções' AND e.slug = '${EVENT_SLUG}'
ON CONFLICT (event_id, sequence_order) DO NOTHING;

COMMIT;
SQL

echo "==> Seed finished"
echo "Organizador: ${ORGANIZER_EMAIL} / ${ORGANIZER_PASSWORD}"
echo "Portaria:    ${GATE_EMAIL} / ${GATE_PASSWORD}"
