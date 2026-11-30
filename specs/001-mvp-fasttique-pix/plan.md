# Implementation Plan: MVP Bilheteria Digital Pix-First (FastTique)

**Branch**: `001-mvp-fasttique-pix` | **Date**: 2026-11-29 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-mvp-fasttique-pix/spec.md`

## Summary

O MVP entrega o ciclo completo **compra → ingresso → portaria** do Festival Favo Sonoro (Paranaguá, ~500 pessoas, 2 celulares na portaria), com venda exclusivamente via Pix, sem conta para o comprador, split nativo, taxa de plataforma de 5% desde o piloto e abertura de vendas em janeiro.

Abordagem técnica (derivada da Constituição v1.0.0):

- **Monorepo** com `frontend/` (Astro + Tailwind, HTML estático na Netlify; ilhas React apenas para lotes/checkout, ingresso, portaria e painel) e `backend/` (monólito modular Java 21 + Spring Boot 3 com Virtual Threads) na OCI ARM64 via Docker Compose + Caddy.
- **PostgreSQL gerenciado** como fonte única de verdade: estoque por lote protegido por `@Transactional` + `@Lock(PESSIMISTIC_WRITE)` sobre todos os lotes do evento; check-in por `UPDATE ... WHERE status = 'VALID'` atômico; todo webhook gravado em `webhook_logs` imutável antes de qualquer regra de negócio.
- **Pagamentos** atrás de `PaymentGatewayPort` (Strategy). Adaptador inicial: Mercado Pago (Pix + split Marketplace via `application_fee`, com token OAuth do organizador). Efí permanece como alternativa sem alterar o domínio. Todo valor em centavos; taxa resolvida por `Evento > Organizador > Global 5%` e congelada no pedido.
- **Portaria PWA** online-first: baixa atômica no servidor; snapshot local (IndexedDB) a cada 60 s; timeout de 2,5 s → validação local + fila sincronizada em lote com alerta explícito de conflito.
- **Fora do escopo (Princípio V)**: Redis, broker, WebSocket/SSE, cadastro self-service, cartão/boleto, NF-e, revenda/transferência, mapa de assentos, app nativo.

## Technical Context

**Language/Version**: Java 21 (Temurin, Virtual Threads) no backend; TypeScript 5.x sobre Node 22 LTS no frontend.

**Primary Dependencies**:
- Backend: Spring Boot 3.5.x (Web, Validation, Data JPA, Security + OAuth2 Resource Server/Nimbus para JWT HS256, Actuator), Flyway, Bucket4j (rate limit em memória), OpenPDF + ZXing (PDF/QR em memória), Micrometer, `RestClient` nativo para Mercado Pago e Brevo (sem SDKs de terceiros).
- Frontend: Astro 5.x, Tailwind CSS 4, React 19 (ilhas), `qr-scanner` (leitura de QR, com fallback WASM onde não há `BarcodeDetector`), `qrcode-generator` (imagem do Pix a partir do Copia e Cola), `idb` (IndexedDB), `@vite-pwa/astro` (service worker/manifest), Vitest + Testing Library, Playwright.

**Storage**: PostgreSQL 16 gerenciado (Supabase, conexão via pooler em modo *session*, usando apenas recursos padrão do Postgres: sem Auth/RLS/Realtime do provedor); IndexedDB no navegador da portaria (snapshot + fila de check-ins/vendas na porta).

**Testing**: JUnit 5 + Testcontainers (PostgreSQL 16) para integração; WireMock para Mercado Pago/Brevo; testes de propriedade/tabela para cálculo de taxa; Vitest para ilhas e lógica offline; Playwright (viewport mobile) para smoke do checkout e da portaria.

**Target Platform**: Backend em Ubuntu 24.04 ARM64 (OCI `VM.Standard.A1.Flex`, Docker Compose, imagem `linux/arm64`); frontend na Netlify (CDN + SSL); clientes: Chrome Android e Safari iOS (câmera exige HTTPS).

**Project Type**: Aplicação web (frontend + backend) em monorepo.

**Performance Goals**: feedback de check-in < 3 s (SC-005; p95 do endpoint < 300 ms); webhook → ingressos liberados em ≤ 10 s (SC-002); seleção de lote → Pix em < 60 s (SC-001); painel com defasagem ≤ 5 s (SC-006); página pública com JS ≤ 60 KB gzip e LCP < 2,5 s em 4G.

**Constraints**: mobile-first em 4G instável; valores monetários sempre em inteiros (centavos); transações curtas (nenhuma chamada HTTP externa dentro de transação com lock); HTTPS obrigatório (Caddy) para webhooks; check-in com timeout de 2,5 s no cliente; operação sem cold start no backend.

**Scale/Scope**: 1 evento ativo, ~500 ingressos, 2 dispositivos de portaria, pico estimado ≤ 20 req/s na abertura de vendas; 4 telas de produto (evento/checkout, ingresso, portaria, painel) + login.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Princípio / Gate | Como o plano atende | Status |
|---|---|---|
| **I. Pix-first, sem atrito** | Astro SSG para `/e/{slug}`; ilhas só para lotes/checkout; Pix via QR + Copia e Cola; polling a cada 2 s em `GET /public/orders/{accessToken}`; Magic Link `/ingresso/{accessToken}`; 1 PDF por pedido (OpenPDF + ZXing em memória) por e-mail; botão `wa.me` manual. Lotes ao vivo vêm de uma ilha que consulta a API (cache de borda de 5 s); o HTML permanece estático. | PASS |
| **II. Split nativo e motor de taxas** | `PaymentGatewayPort` + `MercadoPagoGateway`; taxa em basis points/centavos; precedência `Evento > Organizador > Global 5%` resolvida em `FeeRuleResolver` (Java); snapshot imutável no pedido (trigger). Critérios do gateway (tarifa percentual, split D+0, onboarding CPF/MEI, webhook autenticado + Sandbox) viram checklist da Phase 0. | PASS (condicional à validação do gateway em Sandbox, item R1) |
| **III. Multi-tenant + Concierge** | Shared schema; `organization_id` + `event_id` em todas as tabelas de negócio com FKs compostas; rotas por slug; filtro de tenant no JWT/repositórios; onboarding por seed/script (`infra/scripts/seed-concierge.sh`), sem telas de cadastro. | PASS |
| **IV. Integridade e portaria** | `ReservationService` `@Transactional` + `@Lock(PESSIMISTIC_WRITE)` em todos os lotes do evento (ordenados); `UPDATE ... WHERE status='VALID'` no check-in; QR com token de 256 bits (`SecureRandom`); PWA único com câmera, cortesias, contador +1/-1 e busca; snapshot a cada 60 s; timeout 2,5 s → validação local → fila → sync em lote com alerta de conflito. | PASS |
| **V. YAGNI** | Nenhum item proibido no MVP; sem Redis/broker/WebSocket; polling simples; um único adaptador de gateway; módulos limitados ao ciclo compra-ingresso-portaria. | PASS |
| **VI. Gates financeiros e observabilidade** | Testes bloqueantes: `FeeCalculatorTest` (split 5% em centavos), `WebhookIdempotencyIT`, `LastTicketConcurrencyIT`, `CheckInAtomicityIT`; verificação de assinatura → persistência em `webhook_logs` (append-only) → processamento; `/actuator/health` no UptimeRobot; alerta de HTTP 500 no Discord; endpoints de reenvio e emissão manual. | PASS |
| **Stack** | Astro/Tailwind/React na Netlify; Java 21/Spring Boot 3; OpenPDF + ZXing; e-mail transacional via API REST (Brevo); PostgreSQL gerenciado; OCI A1 + Docker Compose + Caddy. | PASS |
| **Fluxo e gates** | GitHub Actions: testes → build ARM64 → deploy só se verde; checklist Sandbox obrigatório (`docs/sandbox-checklist.md`) antes de dinheiro real; UptimeRobot + runbook do evento (`docs/runbook-evento.md`). | PASS |

**Re-check pós-Phase 1 (data-model + contracts)**: PASS. Nenhuma emenda constitucional necessária.

## Key Technical Decisions

| # | Decisão | Justificativa |
|---|---|---|
| D1 | Monólito modular, pacote por funcionalidade, `port/adapter` apenas em `payment` | Exigência do Princípio II; demais camadas seriam over-engineering (V). |
| D2 | Maven como build | Padrão do ecossistema Spring, menor fricção no CI. |
| D3 | Mercado Pago como gateway do piloto (Efí como plano B) | Split Marketplace via `application_fee` com access token OAuth do vendedor; webhook com `x-signature` (HMAC-SHA256) e Sandbox. Validar Pix + `application_fee`, tarifa e D+0 para CPF/MEI no Sandbox (R1). |
| D4 | Pedido pertence a **um único lote** | Preço e estoque do lote efetivamente reservado; sem divisão de compra entre lotes (edge case de virada simultânea). |
| D5 | Status do lote **calculado** (view), nunca armazenado | Sem job de virada e sem janela de inconsistência: `Ativo` = 1º lote em ordem com saldo > 0 e prazo não vencido; anteriores = `Esgotado`; posteriores = `Em breve`. |
| D6 | Estoque baixado na **reserva** (hold de 10 min = validade do Pix); job a cada 30 s devolve estoque expirado | Cumpre FR-004 e o edge case de Pix expirado. |
| D7 | Pagamento confirmado após expiração → pedido `PAID_LATE` + revisão manual | Nunca viola o estoque total (edge case do spec). |
| D8 | Webhook só carrega o ID do pagamento; o backend **reconsulta** o pagamento no gateway e confere valor e `external_reference` | Fonte de verdade é o gateway; impede confirmação por payload forjado ou valor divergente. |
| D9 | Chamada ao gateway **fora** da transação de reserva; falha → compensação imediata (libera estoque) | Evita lock preso em HTTP externo. |
| D10 | Snapshot da portaria traz **hash SHA-256** do token e CPF mascarado | Celular perdido não vaza tokens utilizáveis nem CPFs completos. |
| D11 | Anti-acúmulo de reservas: máx. 6 ingressos/pedido, máx. 2 pedidos pendentes por CPF/evento, rate limit por IP (Bucket4j) | Impede esgotar o lote com Pix não pagos. |
| D12 | Autenticação JWT HS256 (12 h) para `ORGANIZER` e `DOOR_OPERATOR`; sem refresh no MVP | Sessão cobre a noite do evento; usuários criados no Concierge. |
| D13 | E-mail via Brevo (REST), com até 3 tentativas e status por pedido | Limite diário do plano gratuito é maior que o do Resend (confirmar, R4); falha não bloqueia o Magic Link. |

## Phase 0 — Pesquisa registrada em `research.md`

- **R1 (bloqueante)**: no Sandbox, confirmar Pix com `application_fee` usando token OAuth de vendedor, tarifa Pix aplicável, prazo de liquidação para CPF/MEI e formato de `fee_details` na consulta do pagamento. Se falhar, ativar plano B (Efí).
- **R2 (decidido)**: Supabase (pooler *session*); confirmar o plano pago a usar durante a janela de vendas para evitar pausa do projeto gratuito.
- **R3**: `qr-scanner` em Safari iOS (aba e modo standalone) e Chrome Android de entrada; latência de leitura em baixa luz.
- **R4**: limites diários do Brevo, SPF/DKIM/DMARC do domínio remetente.
- **R5**: disponibilidade de capacidade A1 na região escolhida (provisionar cedo) e risco de recuperação de instância ociosa do Always Free (avaliar upgrade para Pay As You Go dentro dos limites gratuitos).

## Project Structure

### Documentation (this feature)

```text
specs/001-mvp-fasttique-pix/
├── plan.md              # This file (/speckit-plan command output)
├── research.md          # Phase 0 output (R1–R5)
├── data-model.md        # Phase 1 output
├── quickstart.md        # Phase 1 output
├── contracts/
│   └── api-contracts.md # Phase 1 output
└── tasks.md             # Phase 2 output (/speckit-tasks command - NOT created by /speckit-plan)
```

### Source Code (repository root)

```text
fasttique/
├── .github/
│   └── workflows/
│       ├── backend-ci.yml            # mvn verify (unit + Testcontainers) em PR/push
│       ├── backend-deploy.yml        # needs: tests; buildx linux/arm64 → GHCR → ssh OCI → docker compose up -d
│       └── frontend-ci.yml           # typecheck, vitest, astro build
├── .specify/                         # constitution, templates, scripts do Spec Kit
├── specs/001-mvp-fasttique-pix/      # documentação desta feature (acima)
├── docs/
│   ├── sandbox-checklist.md          # gate obrigatório antes de dinheiro real
│   └── runbook-evento.md             # contingência: reenvio, emissão manual, queda de rede
├── infra/
│   ├── docker-compose.yml            # app + caddy
│   ├── Caddyfile                     # api.<domínio> → app:8080, HTTPS automático
│   ├── .env.example                  # DB_URL, JWT_SECRET, CRED_KEY, MP_*, BREVO_KEY, DISCORD_WEBHOOK, CORS_ORIGINS
│   └── scripts/
│       ├── deploy.sh
│       └── seed-concierge.sh         # cria org/evento/lotes/usuários e vincula credenciais de split
├── backend/
│   ├── pom.xml
│   ├── Dockerfile                    # multi-stage; eclipse-temurin:21-jre; linux/arm64
│   └── src/
│       ├── main/
│       │   ├── java/br/com/fasttique/
│       │   │   ├── FastTiqueApplication.java
│       │   │   ├── common/
│       │   │   │   ├── config/       # SecurityConfig, CorsConfig, JacksonConfig, SchedulingConfig, RateLimitFilter
│       │   │   │   ├── error/        # ApiProblem (RFC 7807), DomainErrorCode, GlobalExceptionHandler
│       │   │   │   ├── tenant/       # TenantContext, TenantGuard (organization_id do JWT)
│       │   │   │   └── util/         # Cpf, TokenGenerator (SecureRandom 32 bytes base64url), MoneyFormat
│       │   │   ├── auth/             # User, UserRepository, JwtService, AuthController
│       │   │   ├── catalog/
│       │   │   │   ├── domain/       # Organization, Event, TicketLot
│       │   │   │   ├── repository/   # OrganizationRepository, EventRepository, TicketLotRepository (@Lock)
│       │   │   │   ├── service/      # LotStatusService, PublicEventService
│       │   │   │   └── web/          # PublicEventController
│       │   │   ├── sales/
│       │   │   │   ├── domain/       # Order, OrderStatus, FeeRule, FeeSnapshot
│       │   │   │   ├── repository/   # OrderRepository
│       │   │   │   ├── service/      # FeeRuleResolver, FeeCalculator, ReservationService,
│       │   │   │   │                 # CheckoutService, OrderExpirationJob (@Scheduled 30 s)
│       │   │   │   └── web/          # PublicOrderController
│       │   │   ├── payment/
│       │   │   │   ├── port/         # PaymentGatewayPort, CreatePixChargeCommand, PixCharge,
│       │   │   │   │                 # GatewayPayment, WebhookVerification
│       │   │   │   ├── mercadopago/  # MercadoPagoGateway, MercadoPagoClient, MercadoPagoWebhookVerifier
│       │   │   │   ├── webhook/      # WebhookController, WebhookIngestionService,
│       │   │   │   │                 # PaymentConfirmationService, WebhookLog, WebhookLogRepository
│       │   │   │   └── security/     # CredentialCipher (AES-GCM para tokens de recebedor)
│       │   │   ├── ticketing/
│       │   │   │   ├── domain/       # Ticket, TicketCategory, TicketStatus
│       │   │   │   ├── service/      # TicketIssuanceService
│       │   │   │   ├── pdf/          # TicketPdfRenderer (OpenPDF + ZXing)
│       │   │   │   └── web/          # MagicLinkController (dados + PDF por accessToken)
│       │   │   ├── notification/     # TransactionalEmailService, BrevoEmailClient
│       │   │   ├── checkin/
│       │   │   │   ├── domain/       # CheckInAttempt, DoorSaleEntry
│       │   │   │   ├── service/      # CheckInService, SnapshotService, OfflineSyncService, DoorSaleService
│       │   │   │   └── web/          # CheckInController
│       │   │   ├── organizer/
│       │   │   │   ├── service/      # DashboardService, CourtesyService, ContingencyService
│       │   │   │   └── web/          # OrganizerController
│       │   │   └── ops/              # ErrorAlertNotifier (Discord/Telegram), HealthConfig
│       │   └── resources/
│       │       ├── application.yml
│       │       ├── application-prod.yml
│       │       └── db/
│       │           ├── migration/    # V1__schema.sql, V2__guards_triggers.sql, V3__views.sql
│       │           └── seed/         # R__favo_sonoro_dev.sql (somente dev/sandbox)
│       └── test/java/br/com/fasttique/
│           ├── sales/                # FeeCalculatorTest*, FeeRulePrecedenceTest, LastTicketConcurrencyIT*,
│           │                         # LotTurnoverIT, OrderExpirationIT
│           ├── payment/              # WebhookIdempotencyIT*, MercadoPagoSignatureTest, LatePaymentIT
│           ├── checkin/              # CheckInAtomicityIT*, OfflineSyncIT, DoorSaleIT
│           ├── db/                   # TenantIsolationIT
│           └── support/              # PostgresContainerSupport, WireMockMercadoPago, Fixtures
│                                     # (* = gate bloqueante do Princípio VI)
└── frontend/
    ├── package.json
    ├── astro.config.mjs              # output: 'static'; integrações: react, pwa
    ├── tsconfig.json
    ├── netlify.toml                  # rewrites: /ingresso/*, /portaria/*, /painel/* → index.html (200)
    ├── public/
    │   ├── manifest.webmanifest
    │   ├── icons/
    │   └── sounds/                   # liberado.mp3, negado.mp3
    ├── src/
    │   ├── layouts/BaseLayout.astro
    │   ├── pages/
    │   │   ├── index.astro
    │   │   ├── e/[slug].astro        # getStaticPaths: lista eventos publicados da API no build
    │   │   ├── ingresso/index.astro  # Magic Link; token lido de location.pathname
    │   │   ├── portaria/index.astro  # PWA da portaria (noindex)
    │   │   ├── painel/index.astro    # painel do organizador (noindex)
    │   │   └── entrar.astro          # login de organizador/operador
    │   ├── components/
    │   │   ├── checkout/             # LotList.tsx, CheckoutForm.tsx, PixPayment.tsx, useOrderPolling.ts
    │   │   ├── ticket/               # TicketView.tsx, WhatsAppShareButton.tsx
    │   │   ├── portaria/             # PortariaApp.tsx, Scanner.tsx, SearchPanel.tsx,
    │   │   │                         # DoorCounter.tsx, SyncStatus.tsx, ScanFeedback.tsx
    │   │   └── painel/               # Dashboard.tsx, CourtesyManager.tsx, OrdersContingency.tsx, AlertsPanel.tsx
    │   ├── lib/
    │   │   ├── api.ts                # fetch tipado, Idempotency-Key, timeout 2,5 s
    │   │   ├── auth.ts, cpf.ts, money.ts, audio.ts
    │   │   └── offline/              # db.ts (IndexedDB), snapshot.ts, queue.ts, sync.ts, hash.ts (SHA-256)
    │   └── styles/global.css
    └── tests/
        ├── unit/                     # cpf, money, offline queue/sync, snapshot matching
        └── e2e/                      # checkout.spec.ts, portaria.spec.ts (Playwright mobile)
```

**Structure Decision**: Aplicação web em monorepo (`backend/` + `frontend/` + `infra/`), pois a Constituição fixa dois runtimes independentes (Netlify e OCI) que evoluem juntos na mesma branch de feature. O backend é um monólito modular em pacotes por funcionalidade (`catalog`, `sales`, `payment`, `ticketing`, `notification`, `checkin`, `organizer`, `auth`, `ops`), com `port/adapter` somente em `payment`. A rota `/e/{slug}` é gerada em build a partir da API (fonte única de verdade: o banco), enquanto o status dos lotes é atualizado em runtime pela ilha `LotList`. As rotas dinâmicas `/ingresso/{token}`, `/portaria` e `/painel` usam *rewrites* da Netlify para um shell estático.

## Complexity Tracking

Sem violações da Constituição; nenhuma justificativa exigida. Tensões resolvidas sem emenda:

| Tensão | Resolução |
|---|---|
| HTML estático × status de lote em tempo real | Shell estático + uma ilha `LotList` (cache de borda 5 s); ilha é parte do checkout, permitida pelo Princípio I. |