---

description: "Task list for MVP Bilheteria Digital Pix-First (FastTique)"
---

# Tasks: MVP Bilheteria Digital Pix-First (FastTique)

**Input**: Design documents from `/specs/001-mvp-fasttique-pix/`

**Prerequisites**: `plan.md`, `spec.md`, `research.md`, `data-model.md`, `contracts/api-contracts.md`, `quickstart.md`, `.specify/memory/constitution.md`

**Tests**: Included because the Constitution (Principle VI) and `plan.md` define blocking gates: `FeeCalculatorTest`, `FeeRulePrecedenceTest`, `LastTicketConcurrencyIT`, `LotTurnoverIT`, `OrderExpirationIT`, `WebhookIdempotencyIT`, `LatePaymentIT`, `CheckInAtomicityIT`, `OfflineSyncIT`, `DoorSaleIT`, `TenantIsolationIT`.

**Organization**: Tasks follow the requested delivery order: Setup → Foundational → US1 (P1) → US2 (P2) → US3 (P3) → US4 (P4) → Polish. Each story is independently testable.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependency on an incomplete task)
- **[Story]**: `[US1]`…`[US4]` on user-story tasks only; omitted in Setup, Foundational and Polish
- Every task includes an exact file path

## Path Conventions

Monorepo web app: `backend/src/`, `backend/src/test/`, `frontend/src/`, `frontend/tests/`, `infra/`, `docs/`, `.github/workflows/`.

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Initialize the monorepo, Java/Spring + Flyway backend, Astro/Tailwind frontend, infra and CI.

- [x] T001 Create the monorepo skeleton (`backend/`, `frontend/`, `infra/scripts/`, `docs/`, `.github/workflows/`) per `plan.md` §Project Structure
- [x] T002 [P] Create `backend/pom.xml` with Java 21, Spring Boot 3.5.x, and dependencies: Web, Validation, Data JPA, Security + OAuth2 Resource Server, Actuator, Flyway, Bucket4j, OpenPDF, ZXing, Micrometer, Testcontainers, WireMock
- [x] T003 [P] Create `backend/src/main/resources/application.yml` and `application-prod.yml` reading `DB_URL`, `JWT_SECRET`, `CRED_KEY`, `MP_*`, `BREVO_KEY`, `DISCORD_WEBHOOK`, `CORS_ORIGINS`; enable Flyway, scheduling and only `/actuator/health` + `/actuator/health/readiness` in prod
- [x] T004 [P] Create `backend/Dockerfile` (multi-stage, `eclipse-temurin:21-jre`, `linux/arm64`) per `plan.md`
- [x] T005 [P] Create `frontend/package.json`, `frontend/astro.config.mjs` (`output: 'static'`, React + PWA integrations), `frontend/tsconfig.json` and `frontend/netlify.toml` (rewrites for `/ingresso/*`, `/portaria/*`, `/painel/*` → `index.html` 200)
- [x] T006 [P] Configure Tailwind CSS 4 and create `frontend/src/styles/global.css` with mobile-first tokens
- [x] T007 [P] Create `infra/.env.example` with exactly `DB_URL`, `JWT_SECRET`, `CRED_KEY`, `MP_CLIENT_ID`, `MP_CLIENT_SECRET`, `MP_WEBHOOK_SECRET`, `MP_NOTIFICATION_URL`, `MP_OAUTH_REDIRECT_URI`, `BREVO_KEY`, `DISCORD_WEBHOOK`, `CORS_ORIGINS`
- [x] T008 [P] Create `infra/docker-compose.yml` (app + caddy) and `infra/Caddyfile` (`api.<domínio>` → `app:8080`, automatic HTTPS)
- [x] T009 [P] Create `infra/scripts/deploy.sh` and `infra/scripts/seed-concierge.sh` skeletons (org, event, lots, users, split credentials)
- [x] T010 [P] Create `.github/workflows/backend-ci.yml` (`mvn verify`), `.github/workflows/backend-deploy.yml` (tests → buildx `linux/arm64` → GHCR → OCI compose) and `.github/workflows/frontend-ci.yml` (typecheck, Vitest, Astro build)
- [x] T011 [P] Create `docs/sandbox-checklist.md` and `docs/runbook-evento.md` skeletons with R1 and contingency sections
- [ ] T012 [P] Execute the R1 Sandbox checklist from `research.md` and record evidence in `docs/sandbox-checklist.md` **before** any Mercado Pago adapter code (OAuth, `application_fee`, external-bank payment, D+0, `fee_details`, `x-signature`, idempotency, refund) ⏳ PENDENTE — validação manual externa no Sandbox do Mercado Pago (R1); ver `docs/sandbox-checklist.md` (seções 1–4). Deixada aberta intencionalmente. Pacote pronto: `docs/sandbox-t012-runbook.md`, `infra/scripts/sandbox-tunnel.sh`, `infra/scripts/sandbox-order-report.sh`.
- [x] T013 [P] Create test support in `backend/src/test/java/br/com/fasttique/support/`: `PostgresContainerSupport.java` (PostgreSQL 16), `WireMockMercadoPago.java`, `WireMockBrevo.java`, `Fixtures.java`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Entities, migrations V1–V3, JWT security, `PaymentGatewayPort` and shared infrastructure that ALL stories depend on.

**⚠️ CRITICAL**: No user story work can begin until this phase is complete.

- [x] T014 Create `backend/src/main/resources/db/migration/V1__schema.sql` for `platform_settings`, `organizations`, `users`, `events`, `ticket_lots` per `data-model.md` §3.1–3.5, including `fee_percent_bps BETWEEN 0 AND 10000`, `fee_pass_to_buyer NOT NULL DEFAULT false`, `document_type IN ('CPF','CNPJ')`, `role IN ('PLATFORM_ADMIN','ORGANIZER','DOOR_OPERATOR')`, `ck_user_scope`, `slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'`, `max_tickets_per_order BETWEEN 1 AND 10` default 6, `hold_seconds BETWEEN 300 AND 1800` default 600, `ck_lot_stock`, `ux_lot_event_seq`
- [x] T015 Extend `V1__schema.sql` with `orders` and `tickets` per `data-model.md` §3.6–3.7: `buyer_cpf ~ '^[0-9]{11}$'`, `quantity BETWEEN 1 AND 10`, `status IN ('PENDING_PAYMENT','PAID','EXPIRED','CANCELLED','PAID_LATE','REFUNDED')`, `fee_source IN ('EVENT','ORGANIZER','GLOBAL')`, `fee_mode IN ('PERCENT','FIXED','HYBRID')`, `ck_order_subtotal`, `ck_order_fee_le_subtotal`, `ck_order_total`, `ck_order_net`, `ux_order_idem`, `ux_order_gateway_payment`, `category IN ('PAID','COURTESY','ARTIST','STAFF','VIP','MANUAL')`, `issuance_mode IN ('QR','LIST_ONLY')`, `status IN ('VALID','CHECKED_IN','CANCELLED')`, `ck_ticket_order_category`, `ck_ticket_checkin`, `ux_ticket_qr`, `ux_ticket_order_index`
- [x] T016 Extend `V1__schema.sql` with `webhook_logs`, `door_sale_entries`, `checkin_attempts` per `data-model.md` §3.8–3.10: `provider IN ('MERCADO_PAGO','EFI')`, `processing_status IN ('RECEIVED','PROCESSED','DUPLICATE','IGNORED','REJECTED_SIGNATURE','MANUAL_REVIEW','FAILED')`, `delta IN (1,-1)`, `ux_door_replay`, `source IN ('ONLINE_SCAN','MANUAL_SEARCH','OFFLINE_SYNC')`, `result IN ('ADMITTED','ALREADY_USED','NOT_FOUND','CANCELLED','CONFLICT_DUPLICATE','CONFLICT_UNKNOWN_TOKEN','CONFLICT_CANCELLED')`, `ux_attempt_replay`
- [x] T017 Create `backend/src/main/resources/db/migration/V2__guards_triggers.sql` per `data-model.md` §3.11: `trg_set_updated_at`, `trg_orders_immutable` (`FT900`), `trg_tickets_immutable` (`FT900`), `webhook_logs` no DELETE/TRUNCATE and single-update guard
- [x] T018 Create `backend/src/main/resources/db/migration/V3__views.sql` per `data-model.md` §3.12 with only `v_ticket_lot_status`, `v_lot_sales`, `v_event_dashboard`; no business SQL functions for stock or fees
- [x] T019 Create `backend/src/main/resources/db/seed/R__favo_sonoro_dev.sql` per `data-model.md` §6 (dev/sandbox only; prices/capacity/dates are placeholders)
- [x] T020 Implement common errors in `backend/src/main/java/br/com/fasttique/common/error/`: `ApiProblem.java` (RFC 7807 with `code` and `traceId`), `DomainErrorCode.java`, `GlobalExceptionHandler.java`
- [x] T021 Implement common config in `backend/src/main/java/br/com/fasttique/common/config/`: `SecurityConfig.java` (public/webhook routes open, JWT elsewhere), `CorsConfig.java` (`CORS_ORIGINS`), `JacksonConfig.java`, `SchedulingConfig.java`
- [x] T022 Implement `backend/src/main/java/br/com/fasttique/common/config/RateLimitFilter.java` (Bucket4j per IP: orders 10/min, order status 90/min, login 10/min, webhooks 120/min; `429 RATE_LIMITED` with `Retry-After`)
- [x] T023 Implement tenant isolation in `backend/src/main/java/br/com/fasttique/common/tenant/`: `TenantContext.java`, `TenantGuard.java` (JWT `organization_id` must match the event; mismatch returns 404)
- [x] T024 Implement `backend/src/main/java/br/com/fasttique/common/util/`: `Cpf.java` (digits only + check digits), `TokenGenerator.java` (`SecureRandom` 32 bytes → base64url), `MoneyFormat.java` (integer cents)
- [x] T025 [P] Create catalog entities in `backend/src/main/java/br/com/fasttique/catalog/domain/`: `Organization.java`, `Event.java`, `TicketLot.java` with the constraints from `data-model.md` §3.2–3.5
- [x] T026 [P] Create auth entity in `backend/src/main/java/br/com/fasttique/auth/domain/`: `User.java`, `UserRole.java`
- [x] T027 [P] Create sales entities in `backend/src/main/java/br/com/fasttique/sales/domain/`: `Order.java`, `OrderStatus.java`, `FeeRule.java`, `FeeSnapshot.java`
- [x] T028 [P] Create ticketing entities in `backend/src/main/java/br/com/fasttique/ticketing/domain/`: `Ticket.java`, `TicketCategory.java`, `TicketStatus.java`
- [x] T029 [P] Create check-in entities in `backend/src/main/java/br/com/fasttique/checkin/domain/`: `CheckInAttempt.java`, `DoorSaleEntry.java`
- [x] T030 [P] Create webhook entity in `backend/src/main/java/br/com/fasttique/payment/webhook/`: `WebhookLog.java`
- [x] T031 [P] Create catalog repositories in `backend/src/main/java/br/com/fasttique/catalog/repository/`: `OrganizationRepository.java`, `EventRepository.java`, `TicketLotRepository.java` (includes `@Lock(PESSIMISTIC_WRITE)` query locking all lots of an event ordered by `sequence_order`)
- [x] T032 [P] Create `backend/src/main/java/br/com/fasttique/auth/repository/UserRepository.java`
- [x] T033 [P] Create `backend/src/main/java/br/com/fasttique/sales/repository/OrderRepository.java` with pending-by-CPF and `expires_at <= now()` queries
- [x] T034 [P] Create `backend/src/main/java/br/com/fasttique/payment/webhook/WebhookLogRepository.java`
- [x] T035 [P] Create check-in repositories in `backend/src/main/java/br/com/fasttique/checkin/repository/`: `CheckInAttemptRepository.java`, `DoorSaleEntryRepository.java`
- [x] T036 Implement `backend/src/main/java/br/com/fasttique/auth/JwtService.java` (HS256, 12 h) and `AuthController.java` (`POST /api/v1/auth/login`, `GET /api/v1/auth/me`)
- [x] T037 Implement the gateway interface in `backend/src/main/java/br/com/fasttique/payment/port/`: `PaymentGatewayPort.java` (Strategy), `CreatePixChargeCommand.java`, `PixCharge.java`, `GatewayPayment.java`, `WebhookVerification.java`
- [x] T038 Implement `backend/src/main/java/br/com/fasttique/payment/security/CredentialCipher.java` (AES-GCM with `CRED_KEY`)
- [x] T039 Implement `backend/src/main/java/br/com/fasttique/ops/ErrorAlertNotifier.java` (Discord, aggregate 1 alert/min) and `HealthConfig.java` (health + readiness)
- [x] T040 Implement frontend shared code: `frontend/src/layouts/BaseLayout.astro`, `frontend/src/lib/api.ts` (typed fetch, `Idempotency-Key`, 2.5 s timeout), `frontend/src/lib/auth.ts`, `frontend/src/lib/cpf.ts`, `frontend/src/lib/money.ts`
- [x] T041 Create `frontend/src/pages/entrar.astro` login page for organizer/operator (JWT stored safely)
- [x] T042 Create the blocking test `backend/src/test/java/br/com/fasttique/db/TenantIsolationIT.java` (no query/FK crosses `organization_id`)

**Checkpoint**: Entities, migrations V1–V3, JWT security and `PaymentGatewayPort` are ready.

---

## Phase 3: User Story 1 — Página Pública, Lotes com `@Lock` e Checkout Pix (Priority: P1) 🎯 MVP

**Goal**: Buyer opens `/e/favo-sonoro`, sees sequential lots with live status, selects quantity, enters name/e-mail/CPF, and receives a Pix QR + copy-and-paste. Stock is reserved under `@Lock` and returned if the Pix is not paid in time.

**Independent Test**: Open `/e/favo-sonoro`, buy 2 tickets from the active lot, fill the minimal data and verify the order is `PENDING_PAYMENT` with Pix QR/copy-and-paste, stock decremented, and expiration returns the stock. Payment confirmation is validated in US2.

### Tests for User Story 1

- [x] T043 [P] [US1] `backend/src/test/java/br/com/fasttique/sales/FeeCalculatorTest.java`: 5% exact in cents, half-up, `min_fee`, `FIXED`, `HYBRID`, `fee_pass_to_buyer`, `net = total − fee − gateway_fee`
- [x] T044 [P] [US1] `backend/src/test/java/br/com/fasttique/sales/FeeRulePrecedenceTest.java`: precedence `EVENT > ORGANIZER > GLOBAL` and immutable snapshot (`UPDATE` fails with `FT900`)
- [x] T045 [P] [US1] `backend/src/test/java/br/com/fasttique/sales/LastTicketConcurrencyIT.java`: N threads for the last ticket → exactly 1 success, stock 0, never negative
- [x] T046 [P] [US1] `backend/src/test/java/br/com/fasttique/sales/LotTurnoverIT.java`: turnover by stock 0 and by `ends_at`; purchase during transition uses the reserved lot price
- [x] T047 [P] [US1] `backend/src/test/java/br/com/fasttique/sales/OrderExpirationIT.java`: `PENDING_PAYMENT` expired → `EXPIRED` and stock returned
- [x] T048 [P] [US1] `backend/src/test/java/br/com/fasttique/sales/CheckoutReservationIT.java`: order creation, stock decrement, Pix payload (`application_fee`, `external_reference`, `date_of_expiration`), and `502 GATEWAY_UNAVAILABLE` compensation returns stock

### Implementation for User Story 1

- [x] T049 [US1] Implement `backend/src/main/java/br/com/fasttique/sales/service/FeeRuleResolver.java` (precedence Event > Organizer > Global 5%)
- [x] T050 [US1] Implement `backend/src/main/java/br/com/fasttique/sales/service/FeeCalculator.java` (`PERCENT`/`FIXED`/`HYBRID`, half-up, `min_fee`, `fee_pass_to_buyer`, integer cents)
- [x] T051 [US1] Implement `backend/src/main/java/br/com/fasttique/sales/service/ReservationService.java` (`@Transactional` + `@Lock(PESSIMISTIC_WRITE)` on all event lots ordered by `sequence_order`; idempotency by `Idempotency-Key`; respect `events.max_tickets_per_order` (default 6; D11 caps at 6); max 2 pending orders per CPF/event; active-lot selection; stock decrement; fee snapshot; errors `FT001` sales closed, `FT002` sold out, `FT003` insufficient stock, `FT004` too many pending, `FT400` invalid quantity, `FT404` event not found)
- [x] T052 [US1] Implement `backend/src/main/java/br/com/fasttique/sales/service/CheckoutService.java`: commit reservation, call gateway **outside** the transaction, persist `gateway_payment_id`/`pix_copy_paste`, compensate (`CANCELLED` + stock return) on failure
- [x] T053 [US1] Implement `backend/src/main/java/br/com/fasttique/sales/service/OrderExpirationJob.java` (`@Scheduled` every 30 s; mark `EXPIRED`, aggregate by lot and return stock)
- [x] T054 [US1] **After R1 is green (T012)**, implement `backend/src/main/java/br/com/fasttique/payment/mercadopago/MercadoPagoGateway.java` and `MercadoPagoClient.java`: `POST /v1/payments` with `payment_method_id: "pix"`, organizer OAuth token, `transaction_amount`, `application_fee`, `external_reference`, `date_of_expiration`, `notification_url`; `GET /v1/payments/{id}` — estrutura criada e condicionada a `app.payment.mode=mercadopago`; ativação permanece bloqueada por R1/T012.
- [x] T055 [US1] Implement `backend/src/main/java/br/com/fasttique/catalog/web/PublicEventController.java` (`GET /api/v1/public/events/{slug}`; `status ∈ ACTIVE|SOLD_OUT|UPCOMING`; `available` only on `ACTIVE`; 404 if not `PUBLISHED`)
- [x] T056 [US1] Implement `backend/src/main/java/br/com/fasttique/sales/web/PublicOrderController.java`: `POST /api/v1/public/events/{slug}/orders` (requires `Idempotency-Key`; validations `quantity` 1…`maxTicketsPerOrder`, `buyer.name` 3–120, valid e-mail, CPF check digits; 201/200 replay/409 conflict) and `GET /api/v1/public/orders/{accessToken}` for `PENDING_PAYMENT` with `pix.copyPaste`; `EXPIRED|CANCELLED` return status only and no tickets
- [x] T057 [US1] Create `frontend/src/pages/e/[slug].astro` with `getStaticPaths` reading published events from the API at build time and rendering banner, date, venue, lineup and the `LotList` island — `getStaticPaths` usa `PUBLIC_EVENT_SLUGS` (fallback `favo-sonoro`) e o evento é carregado da API no runtime pelo island, permitindo build offline.
- [x] T058 [US1] Implement `frontend/src/components/checkout/LotList.tsx` (runtime lot status, 5 s edge cache, selects active lot, disables sold-out/upcoming)
- [x] T059 [US1] Implement `frontend/src/components/checkout/CheckoutForm.tsx` (quantity 1…max, name/e-mail/CPF mask + validation, generates `Idempotency-Key` UUID)
- [x] T060 [US1] Implement `frontend/src/components/checkout/PixPayment.tsx` (QR image from `pix.copyPaste` via `qrcode-generator`, copy button, expiration countdown)
- [x] T061 [US1] Implement `frontend/src/components/checkout/useOrderPolling.ts` (2 s polling; handles `PENDING_PAYMENT|EXPIRED|CANCELLED`; after US2, handles `PAID` by exposing `accessToken`/`tickets` for the checkout, with rendering in T084)
- [x] T062 [US1] Add `frontend/tests/e2e/checkout.spec.ts` Playwright mobile smoke: event → 2 tickets → Pix QR/copy-and-paste → `PENDING_PAYMENT` countdown
- [x] T063 [US1] Wire public-route error mapping to RFC 7807 (`VALIDATION_ERROR`, `INVALID_CPF`, `SALES_NOT_OPEN`, `SOLD_OUT`, `INSUFFICIENT_STOCK`, `TOO_MANY_PENDING_ORDERS`, `IDEMPOTENCY_CONFLICT`, `GATEWAY_UNAVAILABLE`, `RATE_LIMITED`) in `backend/src/main/java/br/com/fasttique/common/error/GlobalExceptionHandler.java`
- [x] T064 [US1] Add `Cache-Control: no-store` and the polling contract (`pollIntervalMs: 2000`) to `backend/src/main/java/br/com/fasttique/sales/web/PublicOrderController.java`

**Checkpoint**: US1 delivers the public page, lot engine with `@Lock` and Pix checkout. Payment confirmation begins in US2.

---

## Phase 4: User Story 2 — Webhook Idempotente, Ingressos, Magic Link, PDF e Brevo (Priority: P2)

**Goal**: Mercado Pago webhook is verified and persisted before processing; confirmation is idempotent; N unique tickets are generated; the buyer gets the Magic Link `/ingresso/{accessToken}`, a PDF by e-mail and a manual WhatsApp share.

**Independent Test**: Confirm a Pix of 2 units, verify exactly 1 `PAID` transition and 2 unique tickets, open `/ingresso/{accessToken}`, download the PDF, receive the Brevo e-mail and open `wa.me` with the link.

### Tests for User Story 2

- [x] T065 [P] [US2] `backend/src/test/java/br/com/fasttique/payment/MercadoPagoSignatureTest.java`: `x-signature` HMAC-SHA256 manifest `id:{data.id};request-id:{x-request-id};ts:{ts};`, constant-time comparison
- [x] T066 [P] [US2] `backend/src/test/java/br/com/fasttique/payment/WebhookIdempotencyIT.java`: duplicate/concurrent deliveries → 1 `PAID`, N unique tickets, 1 e-mail, 1 `webhook_logs` row per delivery
- [x] T067 [P] [US2] `backend/src/test/java/br/com/fasttique/payment/LatePaymentIT.java`: payment after expiration → `PAID_LATE`, stock unchanged, log `MANUAL_REVIEW`
- [x] T068 [P] [US2] `backend/src/test/java/br/com/fasttique/ticketing/TicketIssuanceIT.java`: `quantity` tickets with `ticket_index` 1..N, unique `qr_token`, second emission blocked by `ux_ticket_order_index`
- [x] T069 [P] [US2] `backend/src/test/java/br/com/fasttique/ticketing/TicketPdfRendererTest.java`: one page per ticket, event/holder/QR present, valid PDF bytes
- [x] T070 [P] [US2] `backend/src/test/java/br/com/fasttique/notification/EmailDeliveryIT.java`: WireMock Brevo, 3 attempts, `email_status` transitions, failure does not block the Magic Link
- [x] T071 [P] [US2] `backend/src/test/java/br/com/fasttique/ticketing/MagicLinkIT.java`: order token and courtesy token resolution; 404 unknown; 409 PDF for unpaid order
- [x] T072 [P] [US2] `backend/src/test/java/br/com/fasttique/payment/RefundWebhookIT.java`: `refunded|charged_back` → order `REFUNDED`, `VALID` tickets → `CANCELLED`, alert when any `CHECKED_IN`

### Implementation for User Story 2

- [x] T073 [US2] Implement `backend/src/main/java/br/com/fasttique/payment/mercadopago/MercadoPagoWebhookVerifier.java` (raw body, `x-signature`, `x-request-id`, `MP_WEBHOOK_SECRET`)
- [x] T074 [US2] Implement `backend/src/main/java/br/com/fasttique/payment/webhook/WebhookIngestionService.java`: read raw body (≤ 64 KB), verify signature, persist `webhook_logs` **before** business logic (also for invalid signatures), `REJECTED_SIGNATURE` + 401 `WEBHOOK_SIGNATURE_INVALID`
- [x] T075 [US2] Implement `backend/src/main/java/br/com/fasttique/ticketing/service/TicketIssuanceService.java`: issue `quantity` tickets with `ticket_index` 1..N and `qr_token` from `TokenGenerator` (32 bytes base64url); rely on `ux_ticket_order_index` for idempotency
- [x] T076 [US2] Implement `backend/src/main/java/br/com/fasttique/payment/webhook/PaymentConfirmationService.java`: lock order, `ALREADY_PROCESSED` idempotency, `AMOUNT_MISMATCH` (mapped to API `PAYMENT_AMOUNT_MISMATCH`), `PENDING_PAYMENT → PAID` with gateway fee/net, `EXPIRED|CANCELLED → PAID_LATE` without tickets, `refunded|charged_back → REFUNDED` + cancel `VALID` tickets
- [x] T077 [US2] Implement `backend/src/main/java/br/com/fasttique/payment/webhook/WebhookController.java` (`POST /api/v1/webhooks/{provider}`; 200 `PROCESSED|DUPLICATE|IGNORED|MANUAL_REVIEW`, 401, 429, 500 `FAILED`)
- [x] T078 [US2] Extend `backend/src/main/java/br/com/fasttique/sales/web/PublicOrderController.java` status response: when `PAID`, return `tickets[]` and `pdfUrl`; resolve courtesy ticket tokens (`kind: COURTESY`); mask buyer e-mail (`m***@exemplo.com`)
- [x] T079 [US2] Implement `backend/src/main/java/br/com/fasttique/ticketing/pdf/TicketPdfRenderer.java` (OpenPDF + ZXing in memory, one page per ticket)
- [x] T080 [US2] Implement `backend/src/main/java/br/com/fasttique/notification/BrevoEmailClient.java` (`RestClient`, 3 attempts, timeout, `BREVO_KEY`)
- [x] T081 [US2] Implement `backend/src/main/java/br/com/fasttique/notification/TransactionalEmailService.java`: send order PDF after commit, update `email_status`, `email_attempts`, `email_last_error`, `email_sent_at`
- [x] T082 [US2] Implement `backend/src/main/java/br/com/fasttique/ticketing/web/MagicLinkController.java`: `GET /api/v1/public/orders/{accessToken}/pdf` (`application/pdf`, 409 `INVALID_STATE` if unpaid, 404 unknown)
- [x] T083 [US2] Create `frontend/src/pages/ingresso/index.astro` (token from `location.pathname`, noindex)
- [x] T084 [US2] Implement `frontend/src/components/ticket/TicketView.tsx` (event data, holder, QR per ticket, PDF download, `PAID_LATE` message)
- [x] T085 [US2] Implement `frontend/src/components/ticket/WhatsAppShareButton.tsx` (`https://wa.me/?text=` + encoded Magic Link, manual share only)
- [x] T086 [US2] Add `frontend/tests/e2e/ingresso.spec.ts` Playwright mobile smoke (Magic Link, 2 QR codes, PDF link, WhatsApp link)
- [x] T087 [US2] Add email retry/status observability in `backend/src/main/java/br/com/fasttique/notification/TransactionalEmailService.java` using `ix_orders_email_failed`; expose the status via `backend/src/main/java/br/com/fasttique/sales/repository/OrderRepository.java` for the US3 contingency list (T101)

**Checkpoint**: US2 completes payment confirmation and ticket delivery; US1 checkout now reaches `PAID` with tickets.

---

## Phase 5: User Story 3 — Split, Painel do Organizador e Cortesias/VIP (Priority: P3)

**Goal**: Organizer sees real-time gross/net revenue with the 5% snapshot, sales per lot, courtesies, door sales and check-ins; manages Courtesy/VIP lists and contingency (resend, manual issue, late payment, refunds, alerts).

**Independent Test**: Log in, open the dashboard after a test purchase and verify gross/net with 5%, lot counts; issue one courtesy with QR and one `LIST_ONLY` VIP.

### Tests for User Story 3

- [x] T088 [P] [US3] `backend/src/test/java/br/com/fasttique/organizer/DashboardServiceIT.java`: gross/net/fee/gateway fee, lots, courtesies, check-ins, door sales, `totalEntries`
- [x] T089 [P] [US3] `backend/src/test/java/br/com/fasttique/organizer/CourtesyServiceIT.java`: `QR` vs `LIST_ONLY`, max 50 holders, `MANUAL` requires `note`, e-mail optional
- [x] T090 [P] [US3] `backend/src/test/java/br/com/fasttique/organizer/ContingencyServiceIT.java`: resend e-mail, `ISSUE` late payment, `STOCK_UNAVAILABLE`, `MARK_REFUNDED`, cancel `CHECKED_IN` → 409

### Implementation for User Story 3

- [x] T091 [US3] Implement `backend/src/main/java/br/com/fasttique/organizer/service/DashboardService.java` reading `v_event_dashboard` + `v_lot_sales`, with `ETag`/`If-None-Match` and 304
- [x] T092 [US3] Implement `backend/src/main/java/br/com/fasttique/organizer/service/CourtesyService.java` (`category IN ('COURTESY','ARTIST','STAFF','VIP','MANUAL')`, `issuanceMode IN ('QR','LIST_ONLY')`, max 50 holders, `MANUAL` requires `note`, optional e-mail)
- [x] T093 [US3] Implement `backend/src/main/java/br/com/fasttique/organizer/service/ContingencyService.java` (resend e-mail with optional `toEmail`, resolve `PAID_LATE` with `ISSUE|MARK_REFUNDED`, cancel ticket with `reason`, resend courtesy)
- [x] T094 [US3] Implement `backend/src/main/java/br/com/fasttique/organizer/web/OrganizerController.java` `GET /api/v1/organizer/events/{eventId}/dashboard` with `ORGANIZER|PLATFORM_ADMIN` and tenant scope
- [x] T095 [US3] Add organizer order endpoints to `backend/src/main/java/br/com/fasttique/organizer/web/OrganizerController.java`: `GET /orders` (filters `status`, `q`, `emailStatus`, `limit ≤ 100`, `cursor`), `POST /orders/{orderId}/resend-email`, `POST /orders/{orderId}/resolve-late-payment`
- [x] T096 [US3] Add organizer ticket endpoints to `backend/src/main/java/br/com/fasttique/organizer/web/OrganizerController.java`: `GET/POST /tickets`, `POST /tickets/{ticketId}/cancel`, `POST /tickets/{ticketId}/resend`
- [x] T097 [US3] Add `GET /organizer/events/{eventId}/checkin-alerts` and `POST /organizer/events/{eventId}/checkin-alerts/{id}/acknowledge` to `backend/src/main/java/br/com/fasttique/organizer/web/OrganizerController.java`
- [x] T098 [US3] Create `frontend/src/pages/painel/index.astro` (noindex, auth guard for `ORGANIZER|PLATFORM_ADMIN`)
- [x] T099 [US3] Implement `frontend/src/components/painel/Dashboard.tsx` (3 s polling with `If-None-Match`; revenue, lots, courtesies, check-ins, door, `totalEntries`, alerts)
- [x] T100 [US3] Implement `frontend/src/components/painel/CourtesyManager.tsx` (category, issuance mode, up to 50 holders, note, `sendEmail`)
- [x] T101 [US3] Implement `frontend/src/components/painel/OrdersContingency.tsx` (orders list, resend e-mail, resolve late payment)
- [x] T102 [US3] Implement `frontend/src/components/painel/AlertsPanel.tsx` (open conflicts, acknowledge)
- [x] T103 [US3] Add `frontend/tests/e2e/painel.spec.ts` Playwright smoke (login, dashboard, courtesy QR + list-only)
- [x] T104 [US3] Fill `docs/runbook-evento.md` with resend, manual issue, late payment, refund and network-outage steps
- [x] T105 [US3] Verify tenant isolation on every organizer query in `backend/src/main/java/br/com/fasttique/organizer/service/DashboardService.java` and `ContingencyService.java`

**Checkpoint**: US3 gives the producer financial visibility and courtesy/contingency control.

---

## Phase 6: User Story 4 — Portaria PWA com Resiliência Offline (Priority: P4)

**Goal**: Up to 2 operators use one PWA with QR camera scanning, visual/audio feedback, name/CPF search, `+1/-1` door counter and offline snapshot/sync with explicit conflicts.

**Independent Test**: Two operator sessions read the same QR — first `ADMITTED`, second `ALREADY_USED` with first time/operator; search a CPF; use `+1/-1`; go offline, validate a snapshot ticket, reconnect and sync.

### Tests for User Story 4

- [x] T106 [P] [US4] `backend/src/test/java/br/com/fasttique/checkin/CheckInAtomicityIT.java`: two devices on the same QR → 1 `ADMITTED` + 1 `ALREADY_USED` with first `checked_in_at` and operator
- [x] T107 [P] [US4] `backend/src/test/java/br/com/fasttique/checkin/OfflineSyncIT.java`: idempotent batch by `(deviceId, clientEventId)`; `CONFLICT_*` recorded with `locally_validated = true`
- [x] T108 [P] [US4] `backend/src/test/java/br/com/fasttique/checkin/DoorSaleIT.java`: `+1/-1`, `409 DOOR_COUNT_BELOW_ZERO`, replay returns original result
- [x] T109 [P] [US4] `backend/src/test/java/br/com/fasttique/checkin/SnapshotServiceIT.java`: `qrTokenHash` SHA-256, masked CPF, `LIST_ONLY` included, `ETag`/304

### Implementation for User Story 4

- [x] T110 [US4] Implement `backend/src/main/java/br/com/fasttique/checkin/service/SnapshotService.java` (tickets with `qrTokenHash` SHA-256, `cpfMasked`, `totals`, `ETag`)
- [x] T111 [US4] Implement `backend/src/main/java/br/com/fasttique/checkin/service/CheckInService.java` (atomic `UPDATE ... WHERE status = 'VALID'`, classify `ALREADY_USED`/`CANCELLED`/`NOT_FOUND`, return `firstCheckIn`, record `checkin_attempts`)
- [x] T112 [US4] Implement `backend/src/main/java/br/com/fasttique/checkin/service/OfflineSyncService.java` (batch ≤ 200, idempotent by `(deviceId, clientEventId)`, conflicts `CONFLICT_DUPLICATE|CONFLICT_UNKNOWN_TOKEN|CONFLICT_CANCELLED`, clamp `scannedAt` to `now()`)
- [x] T113 [US4] Implement `backend/src/main/java/br/com/fasttique/checkin/service/DoorSaleService.java` (lock event row, `delta IN (1,-1)`, never negative, idempotency, totals)
- [x] T114 [US4] Implement `backend/src/main/java/br/com/fasttique/checkin/web/CheckInController.java`: `GET /snapshot`, `POST /scans`, `GET /search?q=` (≥ 3 chars, 20 results), `POST /tickets/{ticketId}/check-in`, `POST /door-sales`, `GET /totals`, `POST /sync`
- [x] T115 [US4] Create `frontend/src/pages/portaria/index.astro` (noindex, PWA shell)
- [x] T116 [US4] Implement `frontend/src/components/portaria/PortariaApp.tsx` (tabs: scan, search, door counter, sync status)
- [x] T117 [US4] Implement `frontend/src/components/portaria/Scanner.tsx` (`qr-scanner`, camera permission, online-first, 2.5 s timeout)
- [x] T118 [US4] Implement `frontend/src/components/portaria/ScanFeedback.tsx` (visual + audio `Liberado`/`Já utilizado` with time/operator)
- [x] T119 [US4] Implement `frontend/src/components/portaria/SearchPanel.tsx` (name/CPF search, manual check-in)
- [x] T120 [US4] Implement `frontend/src/components/portaria/DoorCounter.tsx` (`+1/-1`, consolidated totals)
- [x] T121 [US4] Implement `frontend/src/components/portaria/SyncStatus.tsx` (online/offline, queue count, last sync, conflict alerts)
- [x] T122 [P] [US4] Implement `frontend/src/lib/offline/db.ts` (IndexedDB via `idb`: snapshot, local consumed set, queue)
- [x] T123 [P] [US4] Implement `frontend/src/lib/offline/snapshot.ts` (fetch every 60 s with `If-None-Match`, persist)
- [x] T124 [P] [US4] Implement `frontend/src/lib/offline/queue.ts` and `sync.ts` (persist actions, batch ≤ 200, retry on reconnect)
- [x] T125 [P] [US4] Implement `frontend/src/lib/offline/hash.ts` (WebCrypto SHA-256) and `frontend/src/lib/audio.ts` (liberado/negado sounds)
- [x] T126 [US4] Configure PWA assets: `frontend/public/manifest.webmanifest`, service worker via `@vite-pwa/astro`, `frontend/public/icons/`, `frontend/public/sounds/liberado.mp3`, `frontend/public/sounds/negado.mp3`
- [x] T127 [US4] Add `frontend/tests/e2e/portaria.spec.ts` Playwright mobile smoke (2 contexts same QR, search, `+1/-1`, offline queue + sync)
- [x] T128 [US4] Validate the 2.5 s client timeout and p95 < 300 ms for `POST /api/v1/checkin/events/{eventId}/scans` using `backend/src/test/java/br/com/fasttique/checkin/CheckInAtomicityIT.java` for correctness and `frontend/tests/e2e/portaria.spec.ts` for the client timeout; add a timing assertion to `CheckInAtomicityIT` for p95 < 300 ms

**Checkpoint**: US4 works online-first, offline fallback and conflict alerts, independently of US2/US3.

---

## Phase 7: Polish & Cross-Cutting Concerns

- [x] T129 [P] Run `./mvnw verify` in `backend/` (config in `backend/pom.xml`) and fix all Principle VI gate tests
- [x] T130 [P] Run `npm run test` and `npx playwright test` in `frontend/` (config in `frontend/package.json`) and fix failures
- [x] T131 [P] Consolidate final R1 evidence in `docs/sandbox-checklist.md` (OAuth, `application_fee`, external-bank payment, D+0, fee details, webhook signature, idempotency, refund)
- [x] T132 [P] Complete `docs/runbook-evento.md` with event-night procedures and escalation
- [x] T133 Security hardening across `backend/src/main/java/br/com/fasttique/common/config/SecurityConfig.java`, `backend/src/main/java/br/com/fasttique/common/tenant/TenantGuard.java` and `backend/src/main/java/br/com/fasttique/payment/webhook/WebhookIngestionService.java`: secrets, CORS, rate limits, token/CPF masking, raw-body handling, never log `Authorization`
- [x] T134 Observability: verify Discord 500 alerts in `backend/src/main/java/br/com/fasttique/ops/ErrorAlertNotifier.java`, `/actuator/health` + readiness, and UptimeRobot instructions in `docs/runbook-evento.md`
- [x] T135 Performance validation using `backend/src/test/java/br/com/fasttique/checkin/CheckInAtomicityIT.java` and `frontend/tests/e2e/`: check-in p95 < 300 ms, webhook → tickets ≤ 10 s, dashboard ≤ 5 s, public page JS ≤ 60 KB gzip and LCP < 2.5 s
- [x] T136 Mobile/accessibility review of `frontend/src/pages/` and `frontend/src/components/` (touch targets, contrast, audio + visual feedback)
- [x] T137 Run the full `quickstart.md` validation (Supabase, Flyway, backend, Astro, tunnel, Mercado Pago Sandbox, Brevo, smoke test)
- [x] T138 Update `README.md` with setup, run, test and deploy commands
- [x] T139 Final Constitution re-check in `.specify/memory/constitution.md` against `specs/001-mvp-fasttique-pix/spec.md` (Principles I–VI; confirm no out-of-scope item: seat map, resale, NF-e, card/boleto, native app, self-service)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: no dependencies.
- **Foundational (Phase 2)**: depends on Setup; **blocks all user stories**.
- **US1 (Phase 3)**: depends on Foundational; no dependency on US2–US4.
- **US2 (Phase 4)**: depends on Foundational and US1 (orders, Pix charge, status endpoint).
- **US3 (Phase 5)**: depends on Foundational and US2 (paid orders/tickets for the dashboard).
- **US4 (Phase 6)**: depends on Foundational and US2 (tickets to check in).
- **Polish (Phase 7)**: depends on the desired user stories being complete.

### User Story Dependencies

- **US1 (P1)**: MVP; no story dependency.
- **US2 (P2)**: consumes `Order`/`Ticket` and the Pix charge from US1.
- **US3 (P3)**: consumes `PAID` orders and `Ticket` from US1/US2.
- **US4 (P4)**: consumes `Ticket` from US2.

### Within Each User Story

- Tests (gates) must fail before implementation.
- Entities already exist from Phase 2; implement repositories → services → controllers → frontend.
- Core implementation before integration/Playwright.
- Story complete before moving to the next priority (unless parallel staffing).

### Parallel Opportunities

- All Setup tasks marked `[P]` can run in parallel.
- All Foundational entity/repository tasks marked `[P]` can run in parallel.
- All gate tests marked `[P]` can run in parallel.
- Frontend components marked `[P]` can run in parallel once their page shell exists.
- Offline libraries `[P]` in US4 are independent files.

---

## Parallel Example: User Story 1

```bash
# Launch the US1 gate tests together:
Task: "FeeCalculatorTest in backend/src/test/java/br/com/fasttique/sales/FeeCalculatorTest.java"
Task: "FeeRulePrecedenceTest in backend/src/test/java/br/com/fasttique/sales/FeeRulePrecedenceTest.java"
Task: "LastTicketConcurrencyIT in backend/src/test/java/br/com/fasttique/sales/LastTicketConcurrencyIT.java"
Task: "LotTurnoverIT in backend/src/test/java/br/com/fasttique/sales/LotTurnoverIT.java"
```

## Parallel Example: User Story 2

```bash
# Launch the webhook/delivery tests together:
Task: "MercadoPagoSignatureTest in backend/src/test/java/br/com/fasttique/payment/MercadoPagoSignatureTest.java"
Task: "WebhookIdempotencyIT in backend/src/test/java/br/com/fasttique/payment/WebhookIdempotencyIT.java"
Task: "TicketIssuanceIT in backend/src/test/java/br/com/fasttique/ticketing/TicketIssuanceIT.java"
Task: "EmailDeliveryIT in backend/src/test/java/br/com/fasttique/notification/EmailDeliveryIT.java"
```

## Parallel Example: User Story 4

```bash
# Launch the offline libraries together:
Task: "db.ts in frontend/src/lib/offline/db.ts"
Task: "snapshot.ts in frontend/src/lib/offline/snapshot.ts"
Task: "queue.ts + sync.ts in frontend/src/lib/offline/"
Task: "hash.ts + audio.ts in frontend/src/lib/"
```

---

## Implementation Strategy

### MVP First (US1 Only)

1. Complete Phase 1: Setup.
2. Complete Phase 2: Foundational (critical — blocks all stories).
3. Complete Phase 3: US1 (public page, lot engine with `@Lock`, Pix checkout).
4. **STOP and VALIDATE**: run `CheckoutReservationIT` and the Playwright checkout smoke.
5. Deploy/demo the Pix checkout MVP.

### Incremental Delivery

1. Setup + Foundational → foundation ready.
2. US1 → validate → deploy (buy and generate Pix).
3. US2 → validate → deploy (webhook, tickets, Magic Link, PDF, e-mail).
4. US3 → validate → deploy (dashboard, courtesy, contingency).
5. US4 → validate → deploy (portaria PWA, offline).
6. Polish → final gates, runbook, sandbox evidence.

### Parallel Team Strategy

1. Team completes Setup + Foundational together.
2. After Foundational:
   - Developer A: US1 (checkout + Pix).
   - Developer B: US2 (webhook + delivery) once US1 `Order`/`Ticket` are stable.
   - Developer C: US3 (organizer) once US2 emits `PAID` orders/tickets.
   - Developer D: US4 (portaria) once US2 emits tickets.

---

## Task Summary

| Phase | Tasks | Count |
|---|---|---|
| Phase 1 — Setup | T001–T013 | 13 |
| Phase 2 — Foundational | T014–T042 | 29 |
| Phase 3 — US1 (P1) | T043–T064 | 22 |
| Phase 4 — US2 (P2) | T065–T087 | 23 |
| Phase 5 — US3 (P3) | T088–T105 | 18 |
| Phase 6 — US4 (P4) | T106–T128 | 23 |
| Phase 7 — Polish | T129–T139 | 11 |
| **Total** | | **139** |

---

## Notes

- `[P]` tasks touch different files and have no incomplete dependency.
- `[US#]` maps each story task to `spec.md` for traceability.
- Gate tests are mandatory per the Constitution (Principle VI), not optional TDD extras.
- All money values are integer cents; all percentages are basis points (`500` = 5%).
- Never call the gateway inside a transaction holding a lock; always compensate on failure.
- `V3__views.sql` contains only views; stock/fee logic lives in Java.
- R1 (T012) blocks the Mercado Pago adapter (T054); if R1 fails, switch only the `PaymentGatewayPort` implementation to Efí.
- Commit after each task or logical group; stop at checkpoints to validate independently.
