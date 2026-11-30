-- R__favo_sonoro_dev.sql — SOMENTE dev/sandbox.
-- Preços, capacidades e datas são PLACEHOLDERS (data-model.md §6).
-- Usuários (organizador/operadores) são criados por infra/scripts/seed-concierge.sh.

INSERT INTO organizations (id, name, contact_email, gateway)
VALUES ('00000000-0000-0000-0000-000000000001', 'Produtora Favo Sonoro (dev)', 'produtor@example.com', 'MERCADO_PAGO')
ON CONFLICT DO NOTHING;

INSERT INTO events (id, organization_id, slug, title, venue_name, city, starts_at, status, sales_opens_at)
VALUES ('00000000-0000-0000-0000-0000000000e1', '00000000-0000-0000-0000-000000000001',
        'favo-sonoro', 'Festival Favo Sonoro', 'Local a confirmar', 'Paranaguá',
        '2027-03-20 20:00:00-03', 'PUBLISHED', '2027-01-10 12:00:00-03')
ON CONFLICT DO NOTHING;

INSERT INTO ticket_lots (organization_id, event_id, name, sequence_order, price_cents, capacity, available_stock, ends_at)
VALUES
 ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000e1','Lote Promo',1,1500,100,100,NULL),
 ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000e1','1º Lote',   2,2000,200,200,NULL),
 ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000e1','2º Lote',   3,2500,150,150,NULL)
ON CONFLICT DO NOTHING;
