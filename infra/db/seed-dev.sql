-- Idempotent seed for the local mock environment (dev only).
-- Safe to re-run: every insert is guarded by ON CONFLICT / NOT EXISTS.

INSERT INTO organizations (id, name, contact_email, gateway)
SELECT '00000000-0000-0000-0000-000000000001', 'Produtora Favo Sonoro (dev)',
       'produtor@example.com', 'MERCADO_PAGO'
WHERE NOT EXISTS (SELECT 1 FROM events WHERE slug = 'favo-sonoro')
ON CONFLICT (id) DO NOTHING;

INSERT INTO events (id, organization_id, slug, title, venue_name, city, starts_at,
                    status, sales_opens_at, max_tickets_per_order, hold_seconds)
SELECT '00000000-0000-0000-0000-0000000000e1',
       COALESCE((SELECT organization_id FROM events WHERE slug = 'favo-sonoro'),
                '00000000-0000-0000-0000-000000000001'),
       'favo-sonoro', 'Festival Favo Sonoro', 'Paranaguá - PR', 'Paranaguá',
       now() + interval '60 days', 'PUBLISHED', now() - interval '1 day', 6, 600
WHERE NOT EXISTS (SELECT 1 FROM events WHERE slug = 'favo-sonoro');

INSERT INTO ticket_lots (organization_id, event_id, name, sequence_order,
                         price_cents, capacity, available_stock)
SELECT e.organization_id, e.id, lot.name, lot.sequence_order,
       lot.price_cents, lot.capacity, lot.capacity
FROM events e
CROSS JOIN (VALUES
    ('Lote 1', 1, 5000, 200),
    ('Lote 2', 2, 6000, 200)
) AS lot(name, sequence_order, price_cents, capacity)
WHERE e.slug = 'favo-sonoro'
ON CONFLICT (event_id, sequence_order) DO NOTHING;

-- Same password for both dev users: FastTique!2026
INSERT INTO users (organization_id, display_name, email, password_hash, role)
SELECT e.organization_id, u.display_name, u.email,
       '$2a$10$rvyj4v5EEi0oIj1agwBeYeMcLZkzDbVuI3mVmLNqpiiHEjvyirbFa', u.role
FROM events e
CROSS JOIN (VALUES
    ('Produtor Favo Sonoro', 'organizador@favo-sonoro.test', 'ORGANIZER'),
    ('Portaria Favo Sonoro', 'portaria@favo-sonoro.test', 'DOOR_OPERATOR')
) AS u(display_name, email, role)
WHERE e.slug = 'favo-sonoro'
ON CONFLICT (lower(email)) DO NOTHING;
