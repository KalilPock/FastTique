-- FastTique MVP — P1.10 webhook_logs retention by redaction
--
-- The audit row is preserved (append-only, no DELETE/TRUNCATE), but after the
-- retention window the raw payload and sensitive headers/IP are erased. This
-- keeps Principle VI (immutable audit) while bounding PII retention.

ALTER TABLE webhook_logs
    DROP CONSTRAINT IF EXISTS webhook_logs_processing_status_check;
ALTER TABLE webhook_logs
    ADD CONSTRAINT webhook_logs_processing_status_check
    CHECK (processing_status IN ('RECEIVED','PROCESSED','DUPLICATE','IGNORED',
                                 'REJECTED_SIGNATURE','MANUAL_REVIEW','FAILED','REDACTED'));

-- Update guard: allow only the controlled transition to REDACTED (which must
-- erase every sensitive field) while keeping audit metadata immutable.
CREATE OR REPLACE FUNCTION trg_webhook_logs_update_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.processing_status = 'REDACTED' THEN
        IF OLD.processing_status = 'RECEIVED' THEN
            RAISE EXCEPTION 'webhook_logs: não é possível redigir webhook em processamento'
                USING ERRCODE = 'FT900';
        END IF;
        IF (NEW.id, NEW.provider, NEW.received_at, NEW.signature_valid, NEW.event_type,
            NEW.external_id, NEW.dedupe_key)
           IS DISTINCT FROM
           (OLD.id, OLD.provider, OLD.received_at, OLD.signature_valid, OLD.event_type,
            OLD.external_id, OLD.dedupe_key)
        THEN
            RAISE EXCEPTION 'webhook_logs: metadados de auditoria são imutáveis'
                USING ERRCODE = 'FT900';
        END IF;
        IF NEW.source_ip IS NOT NULL
           OR NEW.raw_body <> ''
           OR NEW.payload IS NOT NULL
           OR NEW.headers <> '{}'::jsonb
           OR NEW.query_params <> '{}'::jsonb
        THEN
            RAISE EXCEPTION 'webhook_logs: redação deve remover payload, headers e IP'
                USING ERRCODE = 'FT900';
        END IF;
        RETURN NEW;
    END IF;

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

-- Erases sensitive fields of completed deliveries older than the cutoff.
CREATE OR REPLACE FUNCTION redact_webhook_logs_before(cutoff timestamptz) RETURNS integer
    LANGUAGE plpgsql AS $$
DECLARE
    affected integer;
BEGIN
    UPDATE webhook_logs
       SET source_ip = NULL,
           headers = '{}'::jsonb,
           query_params = '{}'::jsonb,
           raw_body = '',
           payload = NULL,
           processing_status = 'REDACTED',
           processing_note = 'payload expurgado por retenção'
     WHERE received_at < cutoff
       AND processing_status NOT IN ('REDACTED','RECEIVED');
    GET DIAGNOSTICS affected = ROW_COUNT;
    RETURN affected;
END $$;
