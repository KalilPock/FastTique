-- Seed a disposable event for checkout load tests.
-- Run through load/run-local.sh (or psql) with:
--   -v slug=load-1730000000 -v capacity=100000
\set ON_ERROR_STOP on

INSERT INTO organizations (id, name, contact_email, gateway)
VALUES ('00000000-0000-0000-0000-0000000000f0', 'FastTique Load Test',
        'load@fasttique.test', 'MERCADO_PAGO')
ON CONFLICT (id) DO NOTHING;

WITH created AS (
    INSERT INTO events (
        id, organization_id, slug, title, venue_name, city, starts_at, status,
        sales_opens_at, max_tickets_per_order, hold_seconds
    )
    VALUES (
        gen_random_uuid(), '00000000-0000-0000-0000-0000000000f0', :'slug',
        'Carga FastTique', 'Ambiente de carga', 'Local',
        now() + interval '30 days', 'PUBLISHED', now() - interval '1 day', 6, 600
    )
    RETURNING id, organization_id
)
INSERT INTO ticket_lots (
    organization_id, event_id, name, sequence_order, price_cents, capacity, available_stock
)
SELECT organization_id, id, 'Lote de carga', 1, 5000, :capacity, :capacity
FROM created;
