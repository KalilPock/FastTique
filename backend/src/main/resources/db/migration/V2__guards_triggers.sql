-- FastTique MVP — integrity guards and triggers (data-model.md §3.11)

-- updated_at automático ----------------------------------------------------
CREATE FUNCTION trg_set_updated_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN NEW.updated_at := now(); RETURN NEW; END $$;

CREATE TRIGGER set_updated_at BEFORE UPDATE ON organizations FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON events        FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON ticket_lots   FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON orders        FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON tickets       FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- Snapshot financeiro do pedido é imutável ---------------------------------
CREATE FUNCTION trg_orders_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.organization_id, NEW.event_id, NEW.ticket_lot_id, NEW.access_token, NEW.buyer_cpf,
        NEW.quantity, NEW.unit_price_cents, NEW.subtotal_cents,
        NEW.fee_source, NEW.fee_mode, NEW.fee_percent_bps, NEW.fee_fixed_cents, NEW.fee_min_cents,
        NEW.fee_pass_to_buyer, NEW.platform_fee_cents, NEW.total_charged_cents)
       IS DISTINCT FROM
       (OLD.organization_id, OLD.event_id, OLD.ticket_lot_id, OLD.access_token, OLD.buyer_cpf,
        OLD.quantity, OLD.unit_price_cents, OLD.subtotal_cents,
        OLD.fee_source, OLD.fee_mode, OLD.fee_percent_bps, OLD.fee_fixed_cents, OLD.fee_min_cents,
        OLD.fee_pass_to_buyer, OLD.platform_fee_cents, OLD.total_charged_cents)
    THEN
        RAISE EXCEPTION 'orders: snapshot financeiro é imutável' USING ERRCODE = 'FT900';
    END IF;
    IF OLD.gateway_fee_cents IS NOT NULL
       AND (NEW.gateway_fee_cents IS DISTINCT FROM OLD.gateway_fee_cents
            OR NEW.organizer_net_cents IS DISTINCT FROM OLD.organizer_net_cents) THEN
        RAISE EXCEPTION 'orders: tarifa do gateway já registrada' USING ERRCODE = 'FT900';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER orders_immutable BEFORE UPDATE ON orders FOR EACH ROW EXECUTE FUNCTION trg_orders_immutable();

-- Ticket: identidade imutável ---------------------------------------------
CREATE FUNCTION trg_tickets_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.qr_token, NEW.event_id, NEW.organization_id, NEW.order_id, NEW.category)
       IS DISTINCT FROM (OLD.qr_token, OLD.event_id, OLD.organization_id, OLD.order_id, OLD.category) THEN
        RAISE EXCEPTION 'tickets: identidade do ingresso é imutável' USING ERRCODE = 'FT900';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER tickets_immutable BEFORE UPDATE ON tickets FOR EACH ROW EXECUTE FUNCTION trg_tickets_immutable();

-- webhook_logs: sem DELETE/TRUNCATE; UPDATE só grava o resultado ------------
CREATE FUNCTION trg_webhook_logs_no_delete() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'webhook_logs é imutável (append-only)' USING ERRCODE = 'FT900'; END $$;
CREATE TRIGGER webhook_logs_no_delete   BEFORE DELETE   ON webhook_logs FOR EACH ROW       EXECUTE FUNCTION trg_webhook_logs_no_delete();
CREATE TRIGGER webhook_logs_no_truncate BEFORE TRUNCATE ON webhook_logs FOR EACH STATEMENT EXECUTE FUNCTION trg_webhook_logs_no_delete();

CREATE FUNCTION trg_webhook_logs_update_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.processing_status <> 'RECEIVED'
       OR (NEW.id, NEW.provider, NEW.received_at, NEW.source_ip, NEW.headers, NEW.query_params, NEW.raw_body,
           NEW.payload, NEW.signature_valid, NEW.event_type, NEW.external_id, NEW.dedupe_key)
          IS DISTINCT FROM
          (OLD.id, OLD.provider, OLD.received_at, OLD.source_ip, OLD.headers, OLD.query_params, OLD.raw_body,
           OLD.payload, OLD.signature_valid, OLD.event_type, OLD.external_id, OLD.dedupe_key)
    THEN
        RAISE EXCEPTION 'webhook_logs: payload e metadados são imutáveis' USING ERRCODE = 'FT900';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER webhook_logs_update_guard BEFORE UPDATE ON webhook_logs
    FOR EACH ROW EXECUTE FUNCTION trg_webhook_logs_update_guard();
