-- FastTique MVP — core schema (data-model.md §3.1–3.10)
-- All money values are integer cents. Percentages are basis points (500 = 5.00%).

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- §3.1 Extensões e configuração global -------------------------------------
CREATE TABLE platform_settings (
    id                 boolean     PRIMARY KEY DEFAULT true CHECK (id),
    fee_mode           text        NOT NULL DEFAULT 'PERCENT'
                                   CHECK (fee_mode IN ('PERCENT','FIXED','HYBRID')),
    fee_percent_bps    integer     NOT NULL DEFAULT 500 CHECK (fee_percent_bps BETWEEN 0 AND 10000),
    fee_fixed_cents    integer     NOT NULL DEFAULT 0   CHECK (fee_fixed_cents >= 0),
    fee_min_cents      integer     NOT NULL DEFAULT 0   CHECK (fee_min_cents >= 0),
    fee_pass_to_buyer  boolean     NOT NULL DEFAULT false,
    updated_at         timestamptz NOT NULL DEFAULT now()
);
INSERT INTO platform_settings DEFAULT VALUES;

-- §3.2 organizations --------------------------------------------------------
CREATE TABLE organizations (
    id                       uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    name                     text        NOT NULL,
    legal_name               text,
    document_type            text        CHECK (document_type IN ('CPF','CNPJ')),
    document_number          text,
    contact_email            text        NOT NULL,
    gateway                  text        NOT NULL DEFAULT 'MERCADO_PAGO' CHECK (gateway IN ('MERCADO_PAGO','EFI')),
    gateway_account_id       text,
    gateway_credentials_enc  bytea,
    gateway_onboarded_at     timestamptz,
    fee_mode                 text        CHECK (fee_mode IN ('PERCENT','FIXED','HYBRID')),
    fee_percent_bps          integer     CHECK (fee_percent_bps BETWEEN 0 AND 10000),
    fee_fixed_cents          integer     CHECK (fee_fixed_cents >= 0),
    fee_min_cents            integer     CHECK (fee_min_cents >= 0),
    fee_pass_to_buyer        boolean,
    active                   boolean     NOT NULL DEFAULT true,
    created_at               timestamptz NOT NULL DEFAULT now(),
    updated_at               timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_org_fee_rule_all_or_none CHECK (
        (fee_mode IS NULL AND fee_percent_bps IS NULL AND fee_fixed_cents IS NULL
                          AND fee_min_cents IS NULL AND fee_pass_to_buyer IS NULL)
     OR (fee_mode IS NOT NULL AND fee_percent_bps IS NOT NULL AND fee_fixed_cents IS NOT NULL
                          AND fee_min_cents IS NOT NULL AND fee_pass_to_buyer IS NOT NULL))
);

-- §3.3 users ---------------------------------------------------------------
CREATE TABLE users (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  uuid        REFERENCES organizations(id),
    email            text        NOT NULL,
    password_hash    text        NOT NULL,
    display_name     text        NOT NULL,
    role             text        NOT NULL CHECK (role IN ('PLATFORM_ADMIN','ORGANIZER','DOOR_OPERATOR')),
    active           boolean     NOT NULL DEFAULT true,
    last_login_at    timestamptz,
    created_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_user_scope CHECK ((role = 'PLATFORM_ADMIN') = (organization_id IS NULL))
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));
CREATE INDEX ix_users_org ON users (organization_id);

-- §3.4 events --------------------------------------------------------------
CREATE TABLE events (
    id                      uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id         uuid        NOT NULL REFERENCES organizations(id),
    slug                    text        NOT NULL CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    title                   text        NOT NULL,
    description             text,
    banner_url              text,
    venue_name              text        NOT NULL,
    venue_address           text,
    city                    text,
    starts_at               timestamptz NOT NULL,
    doors_open_at           timestamptz,
    timezone                text        NOT NULL DEFAULT 'America/Sao_Paulo',
    lineup                  jsonb       NOT NULL DEFAULT '[]'::jsonb,
    status                  text        NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','PUBLISHED','CLOSED')),
    sales_opens_at          timestamptz,
    max_tickets_per_order   smallint    NOT NULL DEFAULT 6   CHECK (max_tickets_per_order BETWEEN 1 AND 10),
    hold_seconds            integer     NOT NULL DEFAULT 600 CHECK (hold_seconds BETWEEN 300 AND 1800),
    fee_mode                text        CHECK (fee_mode IN ('PERCENT','FIXED','HYBRID')),
    fee_percent_bps         integer     CHECK (fee_percent_bps BETWEEN 0 AND 10000),
    fee_fixed_cents         integer     CHECK (fee_fixed_cents >= 0),
    fee_min_cents           integer     CHECK (fee_min_cents >= 0),
    fee_pass_to_buyer       boolean,
    created_at              timestamptz NOT NULL DEFAULT now(),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ux_events_slug UNIQUE (slug),
    CONSTRAINT ux_events_id_org UNIQUE (id, organization_id),
    CONSTRAINT ck_event_fee_rule_all_or_none CHECK (
        (fee_mode IS NULL AND fee_percent_bps IS NULL AND fee_fixed_cents IS NULL
                          AND fee_min_cents IS NULL AND fee_pass_to_buyer IS NULL)
     OR (fee_mode IS NOT NULL AND fee_percent_bps IS NOT NULL AND fee_fixed_cents IS NOT NULL
                          AND fee_min_cents IS NOT NULL AND fee_pass_to_buyer IS NOT NULL))
);
CREATE INDEX ix_events_org ON events (organization_id);

-- §3.5 ticket_lots ---------------------------------------------------------
CREATE TABLE ticket_lots (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  uuid        NOT NULL,
    event_id         uuid        NOT NULL,
    name             text        NOT NULL,
    sequence_order   smallint    NOT NULL CHECK (sequence_order > 0),
    price_cents      integer     NOT NULL CHECK (price_cents > 0),
    capacity         integer     NOT NULL CHECK (capacity > 0),
    available_stock  integer     NOT NULL,
    ends_at          timestamptz,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_lot_stock CHECK (available_stock BETWEEN 0 AND capacity),
    CONSTRAINT fk_lot_event FOREIGN KEY (event_id, organization_id) REFERENCES events (id, organization_id),
    CONSTRAINT ux_lot_event_seq UNIQUE (event_id, sequence_order),
    CONSTRAINT ux_lot_id_event UNIQUE (id, event_id)
);

-- §3.6 orders --------------------------------------------------------------
CREATE TABLE orders (
    id                   uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id      uuid        NOT NULL,
    event_id             uuid        NOT NULL,
    ticket_lot_id        uuid        NOT NULL,
    access_token         text        NOT NULL,
    idempotency_key      uuid        NOT NULL,

    buyer_name           text        NOT NULL,
    buyer_email          text        NOT NULL,
    buyer_cpf            text        NOT NULL CHECK (buyer_cpf ~ '^[0-9]{11}$'),

    quantity             integer     NOT NULL CHECK (quantity BETWEEN 1 AND 10),
    unit_price_cents     integer     NOT NULL CHECK (unit_price_cents > 0),
    subtotal_cents       integer     NOT NULL,

    status               text        NOT NULL DEFAULT 'PENDING_PAYMENT'
                         CHECK (status IN ('PENDING_PAYMENT','PAID','EXPIRED','CANCELLED','PAID_LATE','REFUNDED')),
    expires_at           timestamptz NOT NULL,
    paid_at              timestamptz,
    expired_at           timestamptz,

    fee_source           text        NOT NULL CHECK (fee_source IN ('EVENT','ORGANIZER','GLOBAL')),
    fee_mode             text        NOT NULL CHECK (fee_mode IN ('PERCENT','FIXED','HYBRID')),
    fee_percent_bps      integer     NOT NULL,
    fee_fixed_cents      integer     NOT NULL,
    fee_min_cents        integer     NOT NULL,
    fee_pass_to_buyer    boolean     NOT NULL,
    platform_fee_cents   integer     NOT NULL CHECK (platform_fee_cents >= 0),
    total_charged_cents  integer     NOT NULL,

    gateway_fee_cents    integer     CHECK (gateway_fee_cents >= 0),
    organizer_net_cents  integer,

    gateway              text        NOT NULL CHECK (gateway IN ('MERCADO_PAGO','EFI')),
    gateway_payment_id   text,
    pix_copy_paste       text,

    email_status         text        NOT NULL DEFAULT 'NOT_SENT' CHECK (email_status IN ('NOT_SENT','SENT','FAILED')),
    email_attempts       smallint    NOT NULL DEFAULT 0,
    email_last_error     text,
    email_sent_at        timestamptz,

    created_at           timestamptz NOT NULL DEFAULT now(),
    updated_at           timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_order_event FOREIGN KEY (event_id, organization_id) REFERENCES events (id, organization_id),
    CONSTRAINT fk_order_lot   FOREIGN KEY (ticket_lot_id, event_id)   REFERENCES ticket_lots (id, event_id),
    CONSTRAINT ux_order_access_token UNIQUE (access_token),
    CONSTRAINT ux_order_idem UNIQUE (event_id, idempotency_key),
    CONSTRAINT ux_order_id_event UNIQUE (id, event_id),
    CONSTRAINT ck_order_subtotal CHECK (subtotal_cents = unit_price_cents * quantity),
    CONSTRAINT ck_order_fee_le_subtotal CHECK (platform_fee_cents <= subtotal_cents),
    CONSTRAINT ck_order_total CHECK (
        total_charged_cents = subtotal_cents + CASE WHEN fee_pass_to_buyer THEN platform_fee_cents ELSE 0 END),
    CONSTRAINT ck_order_net CHECK (
        (gateway_fee_cents IS NULL AND organizer_net_cents IS NULL)
     OR (gateway_fee_cents IS NOT NULL AND organizer_net_cents =
            total_charged_cents - platform_fee_cents - gateway_fee_cents))
);

CREATE UNIQUE INDEX ux_order_gateway_payment ON orders (gateway, gateway_payment_id) WHERE gateway_payment_id IS NOT NULL;
CREATE INDEX ix_orders_event_status      ON orders (event_id, status);
CREATE INDEX ix_orders_lot_status        ON orders (ticket_lot_id, status);
CREATE INDEX ix_orders_pending_expiry    ON orders (expires_at) WHERE status = 'PENDING_PAYMENT';
CREATE INDEX ix_orders_pending_by_cpf    ON orders (event_id, buyer_cpf) WHERE status = 'PENDING_PAYMENT';
CREATE INDEX ix_orders_email_failed      ON orders (event_id) WHERE email_status = 'FAILED';
CREATE INDEX ix_orders_late_payment      ON orders (event_id) WHERE status = 'PAID_LATE';

-- §3.7 tickets -------------------------------------------------------------
CREATE TABLE tickets (
    id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id   uuid        NOT NULL,
    event_id          uuid        NOT NULL,
    order_id          uuid,
    ticket_index      smallint    NOT NULL DEFAULT 1,
    category          text        NOT NULL CHECK (category IN ('PAID','COURTESY','ARTIST','STAFF','VIP','MANUAL')),
    issuance_mode     text        NOT NULL DEFAULT 'QR' CHECK (issuance_mode IN ('QR','LIST_ONLY')),
    holder_name       text        NOT NULL,
    holder_cpf        text        CHECK (holder_cpf ~ '^[0-9]{11}$'),
    holder_email      text,
    qr_token          text        NOT NULL,
    access_token      text,
    status            text        NOT NULL DEFAULT 'VALID' CHECK (status IN ('VALID','CHECKED_IN','CANCELLED')),
    checked_in_at     timestamptz,
    checked_in_by     uuid        REFERENCES users(id),
    checked_in_device text,
    checkin_source    text        CHECK (checkin_source IN ('ONLINE_SCAN','MANUAL_SEARCH','OFFLINE_SYNC')),
    issued_by         uuid        REFERENCES users(id),
    note              text,
    cancelled_at      timestamptz,
    cancel_reason     text,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_ticket_event FOREIGN KEY (event_id, organization_id) REFERENCES events (id, organization_id),
    CONSTRAINT fk_ticket_order FOREIGN KEY (order_id, event_id)        REFERENCES orders (id, event_id),
    CONSTRAINT ux_ticket_qr UNIQUE (qr_token),
    CONSTRAINT ux_ticket_order_index UNIQUE (order_id, ticket_index),
    CONSTRAINT ck_ticket_order_category CHECK ((order_id IS NOT NULL) = (category = 'PAID')),
    CONSTRAINT ck_ticket_checkin CHECK (status <> 'CHECKED_IN' OR (checked_in_at IS NOT NULL AND checked_in_by IS NOT NULL))
);

CREATE UNIQUE INDEX ux_ticket_access_token ON tickets (access_token) WHERE access_token IS NOT NULL;
CREATE INDEX ix_tickets_event_status ON tickets (event_id, status);
CREATE INDEX ix_tickets_event_cpf    ON tickets (event_id, holder_cpf) WHERE holder_cpf IS NOT NULL;
CREATE INDEX ix_tickets_event_name   ON tickets (event_id, lower(holder_name) text_pattern_ops);

-- §3.8 webhook_logs (append-only) -----------------------------------------
CREATE TABLE webhook_logs (
    id                 bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    provider           text        NOT NULL CHECK (provider IN ('MERCADO_PAGO','EFI')),
    received_at        timestamptz NOT NULL DEFAULT now(),
    source_ip          inet,
    headers            jsonb       NOT NULL DEFAULT '{}'::jsonb,
    query_params       jsonb       NOT NULL DEFAULT '{}'::jsonb,
    raw_body           text        NOT NULL,
    payload            jsonb,
    signature_valid    boolean     NOT NULL,
    event_type         text,
    external_id        text,
    dedupe_key         text,
    processing_status  text        NOT NULL DEFAULT 'RECEIVED'
                       CHECK (processing_status IN ('RECEIVED','PROCESSED','DUPLICATE','IGNORED',
                                                    'REJECTED_SIGNATURE','MANUAL_REVIEW','FAILED')),
    processed_at       timestamptz,
    processing_note    text,
    order_id           uuid        REFERENCES orders(id)
);
CREATE INDEX ix_webhook_external ON webhook_logs (provider, external_id);
CREATE INDEX ix_webhook_dedupe   ON webhook_logs (dedupe_key);
CREATE INDEX ix_webhook_received ON webhook_logs (received_at);
CREATE INDEX ix_webhook_attention ON webhook_logs (processing_status) WHERE processing_status IN ('MANUAL_REVIEW','FAILED');

-- §3.9 door_sale_entries ---------------------------------------------------
CREATE TABLE door_sale_entries (
    id                bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    organization_id   uuid        NOT NULL,
    event_id          uuid        NOT NULL,
    operator_user_id  uuid        NOT NULL REFERENCES users(id),
    device_id         text        NOT NULL,
    delta             smallint    NOT NULL CHECK (delta IN (1, -1)),
    client_event_id   uuid        NOT NULL,
    occurred_at       timestamptz NOT NULL,
    created_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_door_event FOREIGN KEY (event_id, organization_id) REFERENCES events (id, organization_id),
    CONSTRAINT ux_door_replay UNIQUE (device_id, client_event_id)
);
CREATE INDEX ix_door_event ON door_sale_entries (event_id, created_at);

-- §3.10 checkin_attempts ---------------------------------------------------
CREATE TABLE checkin_attempts (
    id                  bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    organization_id     uuid        NOT NULL,
    event_id            uuid        NOT NULL,
    ticket_id           uuid        REFERENCES tickets(id),
    qr_token_presented  text,
    operator_user_id    uuid        NOT NULL REFERENCES users(id),
    device_id           text        NOT NULL,
    client_event_id     uuid        NOT NULL,
    source              text        NOT NULL CHECK (source IN ('ONLINE_SCAN','MANUAL_SEARCH','OFFLINE_SYNC')),
    result              text        NOT NULL CHECK (result IN
                         ('ADMITTED','ALREADY_USED','NOT_FOUND','CANCELLED',
                          'CONFLICT_DUPLICATE','CONFLICT_UNKNOWN_TOKEN','CONFLICT_CANCELLED')),
    locally_validated   boolean     NOT NULL DEFAULT false,
    scanned_at          timestamptz NOT NULL,
    received_at         timestamptz NOT NULL DEFAULT now(),
    detail              jsonb,
    acknowledged_at     timestamptz,
    acknowledged_by     uuid        REFERENCES users(id),
    CONSTRAINT fk_attempt_event FOREIGN KEY (event_id, organization_id) REFERENCES events (id, organization_id),
    CONSTRAINT ux_attempt_replay UNIQUE (device_id, client_event_id)
);
CREATE INDEX ix_attempt_event_time ON checkin_attempts (event_id, received_at);
CREATE INDEX ix_attempt_open_alerts ON checkin_attempts (event_id)
    WHERE result LIKE 'CONFLICT%' AND acknowledged_at IS NULL;
