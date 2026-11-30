# Data Model: MVP Bilheteria Digital Pix-First (FastTique)

**Feature**: `001-mvp-fasttique-pix` | **Banco**: PostgreSQL 16 | **Migrations**: Flyway

## 1. Convenções

- **Multi-tenant (Shared DB, Shared Schema)**: toda entidade de negócio carrega `organization_id` e `event_id`. O isolamento é reforçado no banco por **FKs compostas** (`(event_id, organization_id) → events(id, organization_id)`), de modo que não existe linha de um tenant apontando para evento de outro.
- **Dinheiro**: sempre `integer` em centavos (`*_cents`). Taxa percentual em *basis points* (`500` = 5,00%).
- **Enums**: `text` + `CHECK` (migração simples e mapeamento JPA trivial).
- **Tempo**: `timestamptz` em UTC; fuso do evento em `events.timezone`.
- **Tokens**: `qr_token` (QR) e `access_token` (Magic Link) são strings *base64url* de 32 bytes aleatórios (256 bits, `SecureRandom`).
- **Mapa de migrations**: `V1__schema.sql` (seções 3.1–3.10), `V2__guards_triggers.sql` (3.11), `V3__views.sql` (3.12 views de status e painel). Reserva, liberação de estoque e cálculo de taxas vivem **exclusivamente no serviço Java** (`@Transactional` + `@Lock`); o banco apenas persiste os snapshots. Seed de desenvolvimento em `db/seed/R__favo_sonoro_dev.sql` (seção 6).

## 2. Visão geral das entidades

```mermaid
erDiagram
    organizations ||--o{ events : "possui"
    organizations ||--o{ users : "tem"
    events ||--o{ ticket_lots : "tem"
    events ||--o{ orders : "recebe"
    ticket_lots ||--o{ orders : "reservado em"
    orders ||--o{ tickets : "gera"
    events ||--o{ tickets : "contém"
    events ||--o{ door_sale_entries : "registra"
    events ||--o{ checkin_attempts : "audita"
    tickets ||--o{ checkin_attempts : "lido em"
    users ||--o{ checkin_attempts : "opera"
    webhook_logs }o--o| orders : "correlaciona"
```

Tabelas pedidas: `organizations`, `events`, `ticket_lots`, `orders`, `tickets`, `webhook_logs`, `door_sale_entries`.
Tabelas de apoio (necessárias aos requisitos): `platform_settings` (taxa global 5%), `users` (JWT de organizador/operador) e `checkin_attempts` (auditoria e alertas de conflito de check-in).

## 3. Schema SQL

### 3.1 Extensões e configuração global

```sql
CREATE EXTENSION IF NOT EXISTS pgcrypto;   -- gen_random_uuid(), gen_random_bytes(), digest()

-- Singleton: padrão global de taxa (último nível da precedência Evento > Organizador > Global)
CREATE TABLE platform_settings (
    id                 boolean     PRIMARY KEY DEFAULT true CHECK (id),
    fee_mode           text        NOT NULL DEFAULT 'PERCENT'
                                   CHECK (fee_mode IN ('PERCENT','FIXED','HYBRID')),
    fee_percent_bps    integer     NOT NULL DEFAULT 500 CHECK (fee_percent_bps BETWEEN 0 AND 10000),  -- 5,00%
    fee_fixed_cents    integer     NOT NULL DEFAULT 0   CHECK (fee_fixed_cents >= 0),
    fee_min_cents      integer     NOT NULL DEFAULT 0   CHECK (fee_min_cents >= 0),
    fee_pass_to_buyer  boolean     NOT NULL DEFAULT false,   -- false = organizador absorve; true = repasse ao comprador
    updated_at         timestamptz NOT NULL DEFAULT now()
);
INSERT INTO platform_settings DEFAULT VALUES;
```

### 3.2 `organizations`

```sql
CREATE TABLE organizations (
    id                       uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    name                     text        NOT NULL,
    legal_name               text,
    document_type            text        CHECK (document_type IN ('CPF','CNPJ')),
    document_number          text,
    contact_email            text        NOT NULL,
    -- Recebedor do split (onboarding Concierge)
    gateway                  text        NOT NULL DEFAULT 'MERCADO_PAGO' CHECK (gateway IN ('MERCADO_PAGO','EFI')),
    gateway_account_id       text,
    gateway_credentials_enc  bytea,      -- AES-GCM (nonce || ciphertext); chave em CRED_KEY, nunca no banco
    gateway_onboarded_at     timestamptz,
    -- Regra de taxa padrão do organizador (opcional; tudo-ou-nada)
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
```

### 3.3 `users` (organizadores e operadores de portaria; criados no Concierge)

```sql
CREATE TABLE users (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  uuid        REFERENCES organizations(id),
    email            text        NOT NULL,
    password_hash    text        NOT NULL,                       -- BCrypt
    display_name     text        NOT NULL,                       -- exibido em "Já utilizado (operador X)"
    role             text        NOT NULL CHECK (role IN ('PLATFORM_ADMIN','ORGANIZER','DOOR_OPERATOR')),
    active           boolean     NOT NULL DEFAULT true,
    last_login_at    timestamptz,
    created_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_user_scope CHECK ((role = 'PLATFORM_ADMIN') = (organization_id IS NULL))
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));
CREATE INDEX ix_users_org ON users (organization_id);
```

### 3.4 `events`

```sql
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
    lineup                  jsonb       NOT NULL DEFAULT '[]'::jsonb,   -- [{"name":"...","role":"..."}]
    status                  text        NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','PUBLISHED','CLOSED')),
    sales_opens_at          timestamptz,                                  -- antes disso, todos os lotes ficam "Em breve"
    max_tickets_per_order   smallint    NOT NULL DEFAULT 6   CHECK (max_tickets_per_order BETWEEN 1 AND 10),
    hold_seconds            integer     NOT NULL DEFAULT 600 CHECK (hold_seconds BETWEEN 300 AND 1800), -- validade do Pix e da reserva
    -- Regra de taxa específica do evento (opcional; tudo-ou-nada) — 1º nível da precedência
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
```

### 3.5 `ticket_lots`

```sql
CREATE TABLE ticket_lots (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  uuid        NOT NULL,
    event_id         uuid        NOT NULL,
    name             text        NOT NULL,                              -- "Lote Promo", "1º Lote", "2º Lote"
    sequence_order   smallint    NOT NULL CHECK (sequence_order > 0),
    price_cents      integer     NOT NULL CHECK (price_cents > 0),
    capacity         integer     NOT NULL CHECK (capacity > 0),
    available_stock  integer     NOT NULL,                              -- saldo (já líquido de reservas pendentes)
    ends_at          timestamptz,                                       -- data/hora limite (virada por tempo)
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_lot_stock CHECK (available_stock BETWEEN 0 AND capacity),
    CONSTRAINT fk_lot_event FOREIGN KEY (event_id, organization_id) REFERENCES events (id, organization_id),
    CONSTRAINT ux_lot_event_seq UNIQUE (event_id, sequence_order),
    CONSTRAINT ux_lot_id_event UNIQUE (id, event_id)
);
-- ux_lot_event_seq já cobre a leitura ordenada por evento.
```

### 3.6 `orders`

```sql
CREATE TABLE orders (
    id                   uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id      uuid        NOT NULL,
    event_id             uuid        NOT NULL,
    ticket_lot_id        uuid        NOT NULL,
    access_token         text        NOT NULL,                  -- Magic Link: /ingresso/{access_token}
    idempotency_key      uuid        NOT NULL,                  -- evita pedido duplicado por duplo toque/retry

    buyer_name           text        NOT NULL,
    buyer_email          text        NOT NULL,
    buyer_cpf            text        NOT NULL CHECK (buyer_cpf ~ '^[0-9]{11}$'),

    quantity             integer     NOT NULL CHECK (quantity BETWEEN 1 AND 10),
    unit_price_cents     integer     NOT NULL CHECK (unit_price_cents > 0),   -- preço do lote efetivamente reservado
    subtotal_cents       integer     NOT NULL,

    status               text        NOT NULL DEFAULT 'PENDING_PAYMENT'
                         CHECK (status IN ('PENDING_PAYMENT','PAID','EXPIRED','CANCELLED','PAID_LATE','REFUNDED')),
    expires_at           timestamptz NOT NULL,
    paid_at              timestamptz,
    expired_at           timestamptz,

    -- Snapshot imutável da regra de taxa (Princípio II)
    fee_source           text        NOT NULL CHECK (fee_source IN ('EVENT','ORGANIZER','GLOBAL')),
    fee_mode             text        NOT NULL CHECK (fee_mode IN ('PERCENT','FIXED','HYBRID')),
    fee_percent_bps      integer     NOT NULL,
    fee_fixed_cents      integer     NOT NULL,
    fee_min_cents        integer     NOT NULL,
    fee_pass_to_buyer    boolean     NOT NULL,
    platform_fee_cents   integer     NOT NULL CHECK (platform_fee_cents >= 0),
    total_charged_cents  integer     NOT NULL,                  -- valor do Pix

    -- Preenchidos uma única vez na confirmação (consulta do pagamento no gateway)
    gateway_fee_cents    integer     CHECK (gateway_fee_cents >= 0),
    organizer_net_cents  integer,

    -- Gateway / Pix
    gateway              text        NOT NULL CHECK (gateway IN ('MERCADO_PAGO','EFI')),
    gateway_payment_id   text,
    pix_copy_paste       text,

    -- Entrega por e-mail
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
```

### 3.7 `tickets`

```sql
CREATE TABLE tickets (
    id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id   uuid        NOT NULL,
    event_id          uuid        NOT NULL,
    order_id          uuid,                                       -- NULL para cortesia/lista VIP/emissão manual
    ticket_index      smallint    NOT NULL DEFAULT 1,             -- 1..N dentro do pedido
    category          text        NOT NULL CHECK (category IN ('PAID','COURTESY','ARTIST','STAFF','VIP','MANUAL')),
    issuance_mode     text        NOT NULL DEFAULT 'QR' CHECK (issuance_mode IN ('QR','LIST_ONLY')),
    holder_name       text        NOT NULL,
    holder_cpf        text        CHECK (holder_cpf ~ '^[0-9]{11}$'),
    holder_email      text,
    qr_token          text        NOT NULL,                       -- conteúdo do QR (opaco, 256 bits)
    access_token      text,                                       -- Magic Link próprio (apenas tickets sem pedido)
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
    CONSTRAINT ux_ticket_order_index UNIQUE (order_id, ticket_index),  -- idempotência de emissão (sem duplicar ingressos)
    CONSTRAINT ck_ticket_order_category CHECK ((order_id IS NOT NULL) = (category = 'PAID')),
    CONSTRAINT ck_ticket_checkin CHECK (status <> 'CHECKED_IN' OR (checked_in_at IS NOT NULL AND checked_in_by IS NOT NULL))
);

CREATE UNIQUE INDEX ux_ticket_access_token ON tickets (access_token) WHERE access_token IS NOT NULL;
CREATE INDEX ix_tickets_event_status ON tickets (event_id, status);
CREATE INDEX ix_tickets_event_cpf    ON tickets (event_id, holder_cpf) WHERE holder_cpf IS NOT NULL;
CREATE INDEX ix_tickets_event_name   ON tickets (event_id, lower(holder_name) text_pattern_ops);
-- Busca por nome contendo termo: ~500 linhas por evento; varredura sequencial filtrada por event_id é suficiente (YAGNI: sem pg_trgm).
```

### 3.8 `webhook_logs` (append-only)

```sql
CREATE TABLE webhook_logs (
    id                 bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    provider           text        NOT NULL CHECK (provider IN ('MERCADO_PAGO','EFI')),
    received_at        timestamptz NOT NULL DEFAULT now(),
    source_ip          inet,
    headers            jsonb       NOT NULL DEFAULT '{}'::jsonb,   -- somente x-signature, x-request-id, content-type, user-agent
    query_params       jsonb       NOT NULL DEFAULT '{}'::jsonb,
    raw_body           text        NOT NULL,                       -- corpo EXATO recebido (limite 64 KB na borda)
    payload            jsonb,                                      -- parse do corpo; NULL se JSON inválido
    signature_valid    boolean     NOT NULL,
    event_type         text,                                       -- ex.: payment.updated
    external_id        text,                                       -- id do pagamento no gateway
    dedupe_key         text,                                       -- provider:external_id:action
    -- Resultado do processamento (única parte mutável, uma única vez)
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
```

> Cada entrega recebida gera **uma linha** (inclusive duplicatas e assinaturas inválidas). A idempotência do negócio **não** depende de unicidade nesta tabela: ela vem da transição atômica do pedido no `PaymentConfirmationService` (seção 4.3).

### 3.9 `door_sale_entries`

```sql
CREATE TABLE door_sale_entries (
    id                bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    organization_id   uuid        NOT NULL,
    event_id          uuid        NOT NULL,
    operator_user_id  uuid        NOT NULL REFERENCES users(id),
    device_id         text        NOT NULL,
    delta             smallint    NOT NULL CHECK (delta IN (1, -1)),
    client_event_id   uuid        NOT NULL,                        -- idempotência (reenvio/sync offline)
    occurred_at       timestamptz NOT NULL,                        -- horário no dispositivo (limitado a now() no servidor)
    created_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_door_event FOREIGN KEY (event_id, organization_id) REFERENCES events (id, organization_id),
    CONSTRAINT ux_door_replay UNIQUE (device_id, client_event_id)
);
CREATE INDEX ix_door_event ON door_sale_entries (event_id, created_at);
```

> O total nunca pode ficar negativo. O serviço trava a linha do evento (`SELECT ... FROM events WHERE id = :e FOR UPDATE`) antes de aceitar um `-1` e verifica `SUM(delta) > 0`. O volume (toques na porta) torna esse lock irrelevante.

### 3.10 `checkin_attempts` (auditoria e alertas)

```sql
CREATE TABLE checkin_attempts (
    id                  bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    organization_id     uuid        NOT NULL,
    event_id            uuid        NOT NULL,
    ticket_id           uuid        REFERENCES tickets(id),
    qr_token_presented  text,                                       -- apenas quando o token não existe (forense)
    operator_user_id    uuid        NOT NULL REFERENCES users(id),
    device_id           text        NOT NULL,
    client_event_id     uuid        NOT NULL,
    source              text        NOT NULL CHECK (source IN ('ONLINE_SCAN','MANUAL_SEARCH','OFFLINE_SYNC')),
    result              text        NOT NULL CHECK (result IN
                         ('ADMITTED','ALREADY_USED','NOT_FOUND','CANCELLED',
                          'CONFLICT_DUPLICATE','CONFLICT_UNKNOWN_TOKEN','CONFLICT_CANCELLED')),
    locally_validated   boolean     NOT NULL DEFAULT false,         -- liberado pelo snapshot local (offline)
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
```

> `ALREADY_USED` (conflito online, comportamento normal) **não** é alerta. `CONFLICT_*` só aparece na sincronização offline, quando o dispositivo liberou localmente algo que o servidor já tinha usado, cancelado ou desconhece.

### 3.11 Triggers de integridade (`V2__guards_triggers.sql`)

```sql
-- updated_at automático
CREATE FUNCTION trg_set_updated_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN NEW.updated_at := now(); RETURN NEW; END $$;

CREATE TRIGGER set_updated_at BEFORE UPDATE ON organizations FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON events        FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON ticket_lots   FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON orders        FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
CREATE TRIGGER set_updated_at BEFORE UPDATE ON tickets       FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- Snapshot financeiro do pedido é imutável; gateway_fee/organizer_net só são gravados uma vez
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

-- Ticket: identidade imutável
CREATE FUNCTION trg_tickets_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.qr_token, NEW.event_id, NEW.organization_id, NEW.order_id, NEW.category)
       IS DISTINCT FROM (OLD.qr_token, OLD.event_id, OLD.organization_id, OLD.order_id, OLD.category) THEN
        RAISE EXCEPTION 'tickets: identidade do ingresso é imutável' USING ERRCODE = 'FT900';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER tickets_immutable BEFORE UPDATE ON tickets FOR EACH ROW EXECUTE FUNCTION trg_tickets_immutable();

-- webhook_logs: sem DELETE/TRUNCATE; UPDATE só grava o resultado do processamento, uma vez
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
```

### 3.12 Views de status de lote e painel

> **Sem funções SQL de negócio no V3.** O cálculo de taxas (percentual/fixo/híbrido, half-up, precedência `Evento > Organizador > Global`) e a reserva/liberação de estoque são implementados **exclusivamente** nos serviços Java (`FeeCalculator`, `FeeRuleResolver`, `ReservationService`, `OrderExpirationJob`), sob `@Transactional` + `@Lock(PESSIMISTIC_WRITE)`. O banco não expõe oráculo SQL de estoque/taxa; os testes de concorrência e de cálculo exercitam o caminho Java real.

```sql
-- Status do lote é CALCULADO (nunca armazenado): sem job de virada, sem janela de inconsistência.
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
       COALESCE(o.gross_cents, 0)       AS gross_cents,          -- total cobrado dos compradores (pedidos PAID)
       COALESCE(o.platform_fee_cents, 0) AS platform_fee_cents,
       COALESCE(o.gateway_fee_cents, 0) AS gateway_fee_cents,
       COALESCE(o.net_cents, 0)         AS organizer_net_cents,  -- líquido do organizador
       COALESCE(t.courtesies_issued, 0) AS courtesies_issued,
       COALESCE(t.checkins_total, 0)    AS checkins_total,
       COALESCE(t.checkins_paid, 0)     AS checkins_paid,
       COALESCE(t.checkins_courtesy, 0) AS checkins_courtesy,
       COALESCE(d.door_sales, 0)        AS door_sales,
       COALESCE(t.checkins_total, 0) + COALESCE(d.door_sales, 0) AS total_entries,   -- confere com pulseiras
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
```

## 4. Transações atômicas

### 4.1 Reserva e baixa de estoque com virada automática de lote

**Algoritmo** (implementado exclusivamente em `ReservationService`, `@Transactional` + `@Lock(PESSIMISTIC_WRITE)` sobre os lotes do evento ordenados por `sequence_order`):

1. Valida evento publicado, quantidade e abertura das vendas.
2. **Trava todos os lotes do evento** em ordem determinística (`@Lock(PESSIMISTIC_WRITE)`, equivalente a `FOR UPDATE`). Funciona como um mutex por evento, sem deadlock e sem depender de re-checagem de `LIMIT` + `SKIP LOCKED` (que poderia escolher o lote errado na virada).
3. Com o lock obtido, trata idempotência (`Idempotency-Key`) e o limite de pedidos pendentes por CPF.
4. Escolhe o **lote ativo** lendo os dados já travados: primeiro por `sequence_order` com saldo > 0 e `ends_at` não vencido. Preço e estoque vêm **desse** lote, então nunca há cobrança com o preço de um lote esgotado.
5. Baixa o estoque (`available_stock = available_stock - :quantity`), resolve a taxa com `FeeRuleResolver`/`FeeCalculator` e grava o pedido `PENDING_PAYMENT` com `expires_at` e o snapshot da taxa. Commit libera os locks.

A chamada ao gateway ocorre **depois** do commit; se falhar, o serviço executa a compensação (`CANCELLED` + devolução do estoque).

Códigos de erro do domínio (mapeados para RFC 7807 na API): `FT001` vendas não abertas · `FT002` esgotado · `FT003` estoque insuficiente (o saldo do lote ativo acompanha o detalhe) · `FT004` pedidos pendentes demais · `FT400` quantidade inválida · `FT404` evento não encontrado · `FT900` violação de imutabilidade.

### 4.2 Devolução de estoque de Pix expirado

`OrderExpirationJob` (`@Scheduled` a cada 30 s) executa em Java, em transação curta:

1. Seleciona pedidos `PENDING_PAYMENT` com `expires_at <= now()` aplicando `@Lock(PESSIMISTIC_WRITE)` por pedido.
2. Marca cada pedido como `EXPIRED` com `expired_at = now()`.
3. Agrega a `quantity` por `ticket_lot_id` e devolve o saldo com `UPDATE ticket_lots SET available_stock = available_stock + :qty WHERE id = :lotId`.

A corrida com a confirmação do pagamento é resolvida pelo lock de linha do pedido: quem chega primeiro vence e o outro enxerga o novo status. Não existe função SQL de liberação de estoque.

### 4.3 Confirmação idempotente do pagamento e emissão dos ingressos

**Algoritmo** (implementado em `PaymentConfirmationService`, `@Transactional`):

1. Carrega o pedido com `@Lock(PESSIMISTIC_WRITE)` (`SELECT ... FOR UPDATE`).
2. Se o pedido já estiver `PAID`, `PAID_LATE` ou `REFUNDED`, retorna `ALREADY_PROCESSED` (idempotência).
3. Se `p_paid_amount_cents <> total_charged_cents`, retorna `AMOUNT_MISMATCH` (revisão manual).
4. Se `status = PENDING_PAYMENT`: grava `status = PAID`, `paid_at`, `gateway_fee_cents` e `organizer_net_cents = total_charged_cents - platform_fee_cents - gateway_fee_cents`; emite `quantity` ingressos com `ticket_index` 1..N e `qr_token` de 32 bytes (`SecureRandom`); retorna `PAID`.
5. Se `status` for `EXPIRED` ou `CANCELLED`: grava `status = PAID_LATE`, `paid_at`, `gateway_fee_cents` e `organizer_net_cents`; **não** emite ingressos (estoque pode ter sido revendido); retorna `PAID_LATE`.

A transação é curta: a reconsulta do pagamento no gateway ocorre antes, fora da transação, e o e-mail é disparado depois do commit. `ux_ticket_order_index` garante que uma segunda emissão jamais duplique ingressos.

**Resolução de `PAID_LATE`** (ação do organizador, via contrato): `ISSUE` retoma o algoritmo 4.1 (trava dos lotes) e, se o lote original ainda tiver saldo ≥ quantidade, baixa o estoque, muda o pedido para `PAID` e emite os ingressos; caso contrário responde `STOCK_UNAVAILABLE` e o organizador devolve o valor no painel do gateway e marca `REFUNDED`.

### 4.4 Check-in atômico (`VALID → CHECKED_IN`)

```sql
-- Escaneamento online (por token) — única instrução decide quem "ganha" a corrida entre dispositivos
UPDATE tickets
   SET status = 'CHECKED_IN', checked_in_at = now(), checked_in_by = :operatorId,
       checked_in_device = :deviceId, checkin_source = :source
 WHERE event_id = :eventId AND qr_token = :qrToken AND status = 'VALID'
RETURNING id, holder_name, category;

-- Check-in manual (busca por nome/CPF): mesma regra, por id
UPDATE tickets
   SET status = 'CHECKED_IN', checked_in_at = now(), checked_in_by = :operatorId,
       checked_in_device = :deviceId, checkin_source = 'MANUAL_SEARCH'
 WHERE event_id = :eventId AND id = :ticketId AND status = 'VALID'
RETURNING id, holder_name, category;
```

`0 linhas` → o serviço faz um `SELECT` para classificar: `ALREADY_USED` (devolve `checked_in_at` e o nome do operador da **primeira** leitura), `CANCELLED` ou `NOT_FOUND`. Na sincronização offline, o `checked_in_at` gravado é o horário do dispositivo limitado a `now()`.

## 5. Máquinas de estado

**Pedido**: `PENDING_PAYMENT → PAID` (webhook aprovado) · `PENDING_PAYMENT → EXPIRED` (job; devolve estoque) · `PENDING_PAYMENT → CANCELLED` (falha ao criar Pix; devolve estoque) · `EXPIRED|CANCELLED → PAID_LATE` (pagamento tardio) · `PAID_LATE → PAID` (ação `ISSUE`) · `PAID|PAID_LATE → REFUNDED` (webhook de estorno ou ação do organizador; ingressos `VALID` viram `CANCELLED`).

**Ingresso**: `VALID → CHECKED_IN` (atômico) · `VALID → CANCELLED` (cancelamento/estorno). Ingresso `CHECKED_IN` não é cancelado automaticamente; estorno nesse caso gera alerta para o organizador.

**Lote** (calculado): `UPCOMING → ACTIVE → SOLD_OUT`, por ordem de sequência, saldo e prazo (view `v_ticket_lot_status`). Se uma reserva expirar e devolver estoque ao lote anterior ao ativo, ele **volta a ser ativo** (comportamento desejado: estoque é do lote mais barato primeiro).

## 6. Seed de desenvolvimento (valores a confirmar com o produtor)

```sql
-- R__favo_sonoro_dev.sql — SOMENTE dev/sandbox. Preços, capacidades e datas são PLACEHOLDERS.
INSERT INTO organizations (id, name, contact_email, gateway)
VALUES ('00000000-0000-0000-0000-000000000001', 'Produtora Favo Sonoro (dev)', 'produtor@example.com', 'MERCADO_PAGO')
ON CONFLICT DO NOTHING;

INSERT INTO events (id, organization_id, slug, title, venue_name, city, starts_at, status, sales_opens_at)
VALUES ('00000000-0000-0000-0000-0000000000e1', '00000000-0000-0000-0000-000000000001',
        'favo-sonoro', 'Festival Favo Sonoro', 'Local a confirmar', 'Paranaguá',
        '2027-03-20 20:00:00-03', 'PUBLISHED', '2027-01-10 12:00:00-03')   -- PLACEHOLDER
ON CONFLICT DO NOTHING;

INSERT INTO ticket_lots (organization_id, event_id, name, sequence_order, price_cents, capacity, available_stock, ends_at)
VALUES
 ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000e1','Lote Promo',1,1500,100,100,NULL),
 ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000e1','1º Lote',   2,2000,200,200,NULL),
 ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000e1','2º Lote',   3,2500,150,150,NULL)
ON CONFLICT DO NOTHING;
-- Usuários (organizador/operadores): criados por infra/scripts/seed-concierge.sh (hash BCrypt gerado fora do SQL).
```

## 7. Invariantes cobertos por testes (gates do Princípio VI)

| Invariante | Teste |
|---|---|
| `platform_fee` = 5% exato em centavos (casos: 1 ingresso, N ingressos, valor com meio centavo, `min_fee`, `FIXED`, `HYBRID`, repasse ao comprador); `total = subtotal + (repasse ? fee : 0)`; `net = total − fee − gateway_fee` | `FeeCalculatorTest` |
| Precedência `Evento > Organizador > Global` e snapshot imutável (UPDATE em coluna congelada falha com `FT900`) | `FeeRulePrecedenceTest` |
| N threads disputando o último ingresso → exatamente 1 sucesso, estoque final 0, nunca negativo | `LastTicketConcurrencyIT` |
| Virada de lote por estoque zero e por `ends_at`; compra na transição usa o preço do lote reservado | `LotTurnoverIT` |
| Webhook duplicado/concorrente → 1 transição `PAID`, N ingressos únicos, 1 e-mail, `webhook_logs` com 1 linha por entrega | `WebhookIdempotencyIT` |
| Pagamento após expiração → `PAID_LATE`, estoque inalterado, log em `MANUAL_REVIEW` | `LatePaymentIT` |
| Dois dispositivos no mesmo QR → 1 `ADMITTED` + 1 `ALREADY_USED` com horário e operador da primeira leitura | `CheckInAtomicityIT` |
| Sync offline em lote idempotente; conflito gera `CONFLICT_*` em `checkin_attempts` | `OfflineSyncIT` |
| Isolamento: nenhuma consulta/FK cruza `organization_id` | `TenantIsolationIT` |