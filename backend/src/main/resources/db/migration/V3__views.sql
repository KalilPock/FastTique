-- FastTique MVP — views only (data-model.md §3.12)
-- No business SQL functions here: stock control and fee calculation live
-- exclusively in the Java services (@Transactional + @Lock).

-- Status do lote é calculado (nunca armazenado).
--   ACTIVE   = primeiro lote (por sequence_order) com saldo > 0 e prazo não vencido, se as vendas já abriram
--   SOLD_OUT = saldo = 0 OU prazo vencido
--   UPCOMING = demais lotes (posteriores ao ativo) ou qualquer lote antes de sales_opens_at
CREATE VIEW v_ticket_lot_status AS
SELECT l.*,
       CASE
         WHEN e.sales_opens_at IS NOT NULL AND e.sales_opens_at > now() THEN 'UPCOMING'
         WHEN l.available_stock = 0 OR (l.ends_at IS NOT NULL AND l.ends_at <= now()) THEN 'SOLD_OUT'
         WHEN l.sequence_order = MIN(l.sequence_order) FILTER (
                 WHERE l.available_stock > 0 AND (l.ends_at IS NULL OR l.ends_at > now())
              ) OVER (PARTITION BY l.event_id) THEN 'ACTIVE'
         ELSE 'UPCOMING'
       END AS computed_status
FROM ticket_lots l
JOIN events e ON e.id = l.event_id;

CREATE VIEW v_lot_sales AS
SELECT l.event_id, l.id AS ticket_lot_id, l.name, l.sequence_order, l.price_cents, l.capacity, l.available_stock,
       COALESCE(SUM(o.quantity) FILTER (WHERE o.status = 'PAID'), 0)            AS sold,
       COALESCE(SUM(o.quantity) FILTER (WHERE o.status = 'PENDING_PAYMENT'), 0) AS pending_hold
FROM ticket_lots l
LEFT JOIN orders o ON o.ticket_lot_id = l.id
GROUP BY l.id;

CREATE VIEW v_event_dashboard AS
SELECT e.id AS event_id, e.organization_id,
       COALESCE(o.paid_orders, 0)       AS paid_orders,
       COALESCE(o.pending_orders, 0)    AS pending_orders,
       COALESCE(o.late_payments, 0)     AS late_payments,
       COALESCE(o.gross_cents, 0)       AS gross_cents,
       COALESCE(o.platform_fee_cents, 0) AS platform_fee_cents,
       COALESCE(o.gateway_fee_cents, 0) AS gateway_fee_cents,
       COALESCE(o.net_cents, 0)         AS organizer_net_cents,
       COALESCE(t.courtesies_issued, 0) AS courtesies_issued,
       COALESCE(t.checkins_total, 0)    AS checkins_total,
       COALESCE(t.checkins_paid, 0)     AS checkins_paid,
       COALESCE(t.checkins_courtesy, 0) AS checkins_courtesy,
       COALESCE(d.door_sales, 0)        AS door_sales,
       COALESCE(t.checkins_total, 0) + COALESCE(d.door_sales, 0) AS total_entries,
       COALESCE(a.open_conflicts, 0)    AS open_conflicts
FROM events e
LEFT JOIN LATERAL (
    SELECT COUNT(*) FILTER (WHERE status = 'PAID')            AS paid_orders,
           COUNT(*) FILTER (WHERE status = 'PENDING_PAYMENT') AS pending_orders,
           COUNT(*) FILTER (WHERE status = 'PAID_LATE')       AS late_payments,
           SUM(total_charged_cents)  FILTER (WHERE status = 'PAID') AS gross_cents,
           SUM(platform_fee_cents)   FILTER (WHERE status = 'PAID') AS platform_fee_cents,
           SUM(gateway_fee_cents)    FILTER (WHERE status = 'PAID') AS gateway_fee_cents,
           SUM(organizer_net_cents)  FILTER (WHERE status = 'PAID') AS net_cents
    FROM orders WHERE event_id = e.id) o ON true
LEFT JOIN LATERAL (
    SELECT COUNT(*) FILTER (WHERE category <> 'PAID' AND status <> 'CANCELLED')      AS courtesies_issued,
           COUNT(*) FILTER (WHERE status = 'CHECKED_IN')                              AS checkins_total,
           COUNT(*) FILTER (WHERE status = 'CHECKED_IN' AND category = 'PAID')        AS checkins_paid,
           COUNT(*) FILTER (WHERE status = 'CHECKED_IN' AND category <> 'PAID')       AS checkins_courtesy
    FROM tickets WHERE event_id = e.id) t ON true
LEFT JOIN LATERAL (
    SELECT SUM(delta) AS door_sales FROM door_sale_entries WHERE event_id = e.id) d ON true
LEFT JOIN LATERAL (
    SELECT COUNT(*) AS open_conflicts FROM checkin_attempts
     WHERE event_id = e.id AND result LIKE 'CONFLICT%' AND acknowledged_at IS NULL) a ON true;
