# API Contracts: MVP Bilheteria Digital Pix-First (FastTique)

**Feature**: `001-mvp-fasttique-pix` | **Base URL**: `https://api.<domínio>/api/v1` | **Versão do contrato**: 1.0

## 1. Convenções gerais

- **Formato**: JSON UTF-8, `camelCase`. Datas em ISO-8601 UTC (`2027-01-10T15:00:00Z`).
- **Dinheiro**: inteiros em centavos, campos `*Cents`. Nunca ponto flutuante.
- **Autenticação**: rotas `public/*` e `webhooks/*` sem JWT. Demais rotas exigem `Authorization: Bearer <jwt>` (HS256, 12 h). Papéis: `ORGANIZER`, `DOOR_OPERATOR`, `PLATFORM_ADMIN`. O `organization_id` do JWT precisa coincidir com o do evento da rota; caso contrário a resposta é `404` (sem revelar existência).
- **Erros**: RFC 7807 (`application/problem+json`) com campos extras `code` e `traceId`:

```json
{
  "type": "urn:fasttique:problem:insufficient-stock",
  "title": "Estoque insuficiente",
  "status": 409,
  "code": "INSUFFICIENT_STOCK",
  "detail": "Restam 1 ingresso(s) no lote ativo.",
  "availableInActiveLot": 1,
  "traceId": "9f2c1c3e"
}
```

- **Idempotência**: `POST /public/events/{slug}/orders` exige `Idempotency-Key` (UUID). Operações de portaria usam `clientEventId` (UUID) por ação + `deviceId`; reenvio devolve o resultado original com `replayed: true`.
- **CORS**: apenas origens listadas em `CORS_ORIGINS` (domínio Netlify de produção e previews autorizados).
- **Cache**: respostas autenticadas e `public/orders/*` usam `Cache-Control: no-store`.

### Catálogo de erros

| HTTP | `code` | Quando |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Campo ausente/inválido (detalhes em `errors[]`) |
| 400 | `INVALID_CPF` | CPF com dígito verificador inválido |
| 401 | `UNAUTHENTICATED` | JWT ausente/expirado |
| 401 | `WEBHOOK_SIGNATURE_INVALID` | Assinatura do webhook inválida |
| 403 | `FORBIDDEN` | Papel sem permissão |
| 404 | `EVENT_NOT_FOUND` / `ORDER_NOT_FOUND` / `TICKET_NOT_FOUND` | Recurso inexistente ou de outro tenant |
| 409 | `SALES_NOT_OPEN` | Antes de `salesOpensAt` |
| 409 | `SOLD_OUT` | Nenhum lote ativo |
| 409 | `INSUFFICIENT_STOCK` | Quantidade maior que o saldo do lote ativo (`availableInActiveLot`) |
| 409 | `TOO_MANY_PENDING_ORDERS` | CPF com 2 pedidos pendentes no evento |
| 409 | `IDEMPOTENCY_CONFLICT` | Mesma `Idempotency-Key` com corpo diferente |
| 409 | `DOOR_COUNT_BELOW_ZERO` | `-1` com contador de venda na porta em 0 |
| 409 | `STOCK_UNAVAILABLE` | `ISSUE` de pagamento tardio sem saldo no lote |
| 409 | `INVALID_STATE` | Transição não permitida (ex.: cancelar ingresso já usado) |
| 422 | `PAYMENT_AMOUNT_MISMATCH` | Valor pago ≠ valor do pedido (visível só ao organizador) |
| 429 | `RATE_LIMITED` | Limite por IP excedido (`Retry-After`) |
| 502 | `GATEWAY_UNAVAILABLE` | Falha ao criar Pix; estoque já devolvido |
| 500 | `INTERNAL_ERROR` | Erro inesperado (dispara alerta no Discord/Telegram) |

### Limites de taxa (por IP, Bucket4j)

| Rota | Limite |
|---|---|
| `POST /public/events/{slug}/orders` | 10/min |
| `GET /public/orders/{accessToken}` | 90/min (polling a cada 2 s) |
| `POST /auth/login` | 10/min |
| `POST /webhooks/{provider}` | 120/min |

## 2. Índice de endpoints e rastreabilidade

| # | Método e rota | Papel | Requisitos |
|---|---|---|---|
| 2.1 | `GET /public/events/{slug}` | público | FR-001, FR-002 |
| 2.2 | `POST /public/events/{slug}/orders` | público | FR-003, FR-004, FR-005, FR-006 |
| 2.3 | `GET /public/orders/{accessToken}` | público | FR-005, FR-008 |
| 2.4 | `GET /public/orders/{accessToken}/pdf` | público | FR-008 |
| 2.5 | `POST /webhooks/{provider}` | gateway | FR-005, FR-007, FR-008 |
| 2.6 | `POST /auth/login`, `GET /auth/me` | todos | FR-010, FR-012 |
| 2.7 | `GET /organizer/events/{eventId}/dashboard` | organizador | FR-010 |
| 2.8 | `GET /organizer/events/{eventId}/orders` | organizador | FR-011 |
| 2.9 | `POST /organizer/events/{eventId}/orders/{orderId}/resend-email` | organizador | FR-011 |
| 2.10 | `POST /organizer/events/{eventId}/orders/{orderId}/resolve-late-payment` | organizador | FR-011 |
| 2.11 | `GET/POST /organizer/events/{eventId}/tickets`, `POST .../{ticketId}/cancel`, `POST .../{ticketId}/resend` | organizador | FR-011 |
| 2.12 | `GET /organizer/events/{eventId}/checkin-alerts`, `POST .../{id}/acknowledge` | organizador | FR-010, FR-014 |
| 2.13 | `GET /checkin/events/{eventId}/snapshot` | operador/organizador | FR-014 |
| 2.14 | `POST /checkin/events/{eventId}/scans` | operador/organizador | FR-013 |
| 2.15 | `GET /checkin/events/{eventId}/search` | operador/organizador | FR-012 |
| 2.16 | `POST /checkin/events/{eventId}/tickets/{ticketId}/check-in` | operador/organizador | FR-012, FR-013 |
| 2.17 | `POST /checkin/events/{eventId}/door-sales`, `GET .../totals` | operador/organizador | FR-012 |
| 2.18 | `POST /checkin/events/{eventId}/sync` | operador/organizador | FR-014 |
| 2.19 | `GET /actuator/health` | monitoramento | Princípio VI |

---

## 3. Público: evento e checkout Pix

### 3.1 `GET /public/events/{slug}` — evento e lotes

Usado no build do Astro (geração estática) e em runtime pela ilha `LotList`. Cache de borda: `Cache-Control: public, s-maxage=5, stale-while-revalidate=10`.

**200**

```json
{
  "id": "00000000-0000-0000-0000-0000000000e1",
  "slug": "favo-sonoro",
  "title": "Festival Favo Sonoro",
  "description": "…",
  "bannerUrl": "https://…/banner.webp",
  "venue": { "name": "…", "address": "…", "city": "Paranaguá" },
  "startsAt": "2027-03-20T23:00:00Z",
  "doorsOpenAt": null,
  "timezone": "America/Sao_Paulo",
  "lineup": [{ "name": "Banda X", "role": "Atração principal" }],
  "salesOpensAt": "2027-01-10T15:00:00Z",
  "maxTicketsPerOrder": 6,
  "lots": [
    { "id": "…", "name": "Lote Promo", "sequenceOrder": 1, "priceCents": 1500, "status": "SOLD_OUT", "endsAt": null },
    { "id": "…", "name": "1º Lote",    "sequenceOrder": 2, "priceCents": 2000, "status": "ACTIVE", "endsAt": null, "available": 37 },
    { "id": "…", "name": "2º Lote",    "sequenceOrder": 3, "priceCents": 2500, "status": "UPCOMING", "endsAt": null }
  ],
  "serverTime": "2027-01-10T15:00:03Z"
}
```

- `status` ∈ `ACTIVE | SOLD_OUT | UPCOMING` (view `v_ticket_lot_status`). `available` só é enviado no lote `ACTIVE`.
- **404** `EVENT_NOT_FOUND` se não existir ou não estiver `PUBLISHED`.

### 3.2 `POST /public/events/{slug}/orders` — criar pedido e cobrança Pix (split nativo)

**Headers**: `Idempotency-Key: <uuid>` (obrigatório).

**Request**

```json
{
  "quantity": 2,
  "buyer": { "name": "Maria da Silva", "email": "maria@exemplo.com", "cpf": "12345678909" }
}
```

**Validações**: `quantity` 1…`maxTicketsPerOrder`; `buyer.name` 3–120 caracteres; e-mail válido; CPF só dígitos (o cliente remove a máscara) com dígito verificador válido.

**Fluxo**

1. Transação de reserva (`ReservationService`, algoritmo do data-model §4.1): trava lotes, escolhe o lote ativo, baixa estoque, grava pedido `PENDING_PAYMENT` com snapshot de taxa. Commit.
2. **Fora da transação**, `PaymentGatewayPort.createPixCharge`: no Mercado Pago, `POST /v1/payments` com o **access token do organizador**, `payment_method_id: "pix"`, `transaction_amount = totalChargedCents / 100` (decimal), `application_fee = platformFeeCents / 100`, `external_reference = orderId`, `date_of_expiration = expiresAt`, `notification_url`.
3. Grava `gateway_payment_id` e `pix_copy_paste`.
4. Falha no passo 2 ou 3: compensação (`status = CANCELLED`, estoque devolvido) e resposta `502 GATEWAY_UNAVAILABLE`.

**201**

```json
{
  "orderId": "8a1e…",
  "accessToken": "Zk3p…43chars",
  "status": "PENDING_PAYMENT",
  "lot": { "id": "…", "name": "1º Lote" },
  "quantity": 2,
  "unitPriceCents": 2000,
  "subtotalCents": 4000,
  "serviceFeeCents": 0,
  "totalCents": 4000,
  "expiresAt": "2027-01-10T15:10:00Z",
  "pix": { "copyPaste": "00020126…", "expiresAt": "2027-01-10T15:10:00Z" },
  "statusUrl": "/api/v1/public/orders/Zk3p…",
  "pollIntervalMs": 2000
}
```

- `serviceFeeCents` > 0 somente quando a regra de taxa tem `feePassToBuyer = true` (`totalCents = subtotalCents + serviceFeeCents`). A taxa interna da plataforma **não** é exposta ao comprador.
- A imagem do QR Pix é renderizada no cliente a partir de `pix.copyPaste`.
- Replay com a mesma `Idempotency-Key` e mesmo corpo → **200** com o pedido original; corpo diferente → **409** `IDEMPOTENCY_CONFLICT`.
- **Erros**: 400, 404, 409 (`SALES_NOT_OPEN`, `SOLD_OUT`, `INSUFFICIENT_STOCK`, `TOO_MANY_PENDING_ORDERS`), 429, 502.

### 3.3 `GET /public/orders/{accessToken}` — status do pedido e Magic Link

Mesma rota para o polling do checkout e para a página `/ingresso/{accessToken}`. Resolve primeiro o token de pedido e, se não achar, o `access_token` de um ingresso de cortesia.

**200 — pendente**

```json
{
  "kind": "ORDER",
  "status": "PENDING_PAYMENT",
  "expiresAt": "2027-01-10T15:10:00Z",
  "totalCents": 4000,
  "pix": { "copyPaste": "00020126…" },
  "event": { "slug": "favo-sonoro", "title": "Festival Favo Sonoro" }
}
```

**200 — pago**

```json
{
  "kind": "ORDER",
  "status": "PAID",
  "paidAt": "2027-01-10T15:03:41Z",
  "event": { "slug": "favo-sonoro", "title": "Festival Favo Sonoro", "startsAt": "2027-03-20T23:00:00Z",
             "venue": { "name": "…", "city": "Paranaguá" } },
  "holder": { "name": "Maria da Silva", "emailMasked": "m***@exemplo.com" },
  "quantity": 2,
  "tickets": [
    { "id": "…", "index": 1, "qrToken": "q8Vd…43chars", "status": "VALID" },
    { "id": "…", "index": 2, "qrToken": "Lm2x…43chars", "status": "VALID" }
  ],
  "pdfUrl": "/api/v1/public/orders/Zk3p…/pdf"
}
```

- `status` ∈ `PENDING_PAYMENT | PAID | EXPIRED | CANCELLED | PAID_LATE | REFUNDED`. Em `PAID_LATE`, `tickets` vem vazio e a tela mostra "pagamento recebido, em análise pelo organizador".
- Cortesia/VIP: `kind: "COURTESY"`, com um único item em `tickets` e `category`.
- **Compartilhar no WhatsApp** (sem endpoint, 100% cliente): `https://wa.me/?text=` + `encodeURIComponent("Meu ingresso para o Festival Favo Sonoro: https://<domínio>/ingresso/<accessToken>")`.
- **404** `ORDER_NOT_FOUND` para token inexistente.

### 3.4 `GET /public/orders/{accessToken}/pdf`

Gera em memória (OpenPDF + ZXing) **1 PDF por pedido** com uma página por ingresso: dados do evento, titular e QR único. Somente para pedidos `PAID` e tickets de cortesia com `issuanceMode = QR`.

- **200** `application/pdf`, `Content-Disposition: attachment; filename="ingresso-favo-sonoro.pdf"`.
- **409** `INVALID_STATE` se o pedido não estiver pago. **404** se o token não existir.

---

## 4. Webhook de pagamento

### 4.1 `POST /webhooks/{provider}` (`provider` ∈ `mercadopago | efi`)

Endpoint único por provedor, resolvido pelo `PaymentGatewayPort` da vez. Deve responder rápido (processamento síncrono leve).

**Pipeline (nesta ordem, Princípios II e VI)**

1. Ler o **corpo bruto** (limite 64 KB) e os parâmetros de query, sem reserializar.
2. **Verificar a assinatura** via `PaymentGatewayPort.verifyWebhook`:
   - Mercado Pago: header `x-signature` (`ts=<ms>,v1=<hex>`); manifesto `id:<data.id da query>;request-id:<header x-request-id>;ts:<ts>;`; HMAC-SHA256 hexadecimal com o *secret* do webhook configurado na aplicação; comparação em tempo constante.
3. **Persistir** uma linha em `webhook_logs` com corpo bruto, cabeçalhos relevantes (nunca `Authorization`), `signature_valid` e `dedupe_key`. Isto ocorre **antes** de qualquer regra de negócio e também para assinaturas inválidas.
4. Assinatura inválida → marcar `REJECTED_SIGNATURE` e responder **401**; nada mais é processado.
5. Correlacionar pedido: primeiro por `gateway_payment_id`; se não achar (falha entre criar o Pix e gravar o ID), buscar o pagamento e usar `external_reference = orderId`.
6. **Reconsultar o pagamento no gateway** (o webhook só carrega o ID): token do organizador descriptografado (`CredentialCipher`). Extrair `status`, valor, `external_reference`, taxa do gateway (`fee_details`) e data de aprovação.
7. Aplicar a regra por status do gateway:

| Status do pagamento | Ação | `processing_status` |
|---|---|---|
| `approved` | `PaymentConfirmationService` (transação única: pedido → `PAID`, N ingressos, taxa do gateway, líquido) e depois e-mail transacional (assíncrono) | `PROCESSED` |
| `approved` e pedido já `PAID`/`PAID_LATE`/`REFUNDED` | nenhuma alteração (idempotência) | `DUPLICATE` |
| `approved` e pedido `EXPIRED`/`CANCELLED` | pedido → `PAID_LATE`; alerta ao organizador | `MANUAL_REVIEW` |
| `approved` com valor ≠ `totalChargedCents` ou `external_reference` divergente | não emite; alerta | `MANUAL_REVIEW` |
| `pending`, `in_process`, `cancelled`, `expired`, `rejected` | nenhuma ação (o job de expiração cuida do estoque) | `IGNORED` |
| `refunded`, `charged_back` | pedido → `REFUNDED`; ingressos `VALID` → `CANCELLED`; se houver `CHECKED_IN`, alerta | `PROCESSED` |

8. Registrar `processing_status`, `processed_at`, `processing_note` e `order_id` na linha do log (única atualização permitida).

**Respostas**

| HTTP | Corpo | Quando |
|---|---|---|
| 200 | `{ "result": "PROCESSED" }` / `"DUPLICATE"` / `"IGNORED"` / `"MANUAL_REVIEW"` | Entrega tratada (inclusive duplicada) |
| 401 | problem `WEBHOOK_SIGNATURE_INVALID` | Assinatura inválida |
| 429 | problem `RATE_LIMITED` | Excesso de entregas por IP |
| 500 | problem `INTERNAL_ERROR` | Falha de processamento; o gateway reenvia e o alerta é disparado. O log fica `FAILED`. |

**Garantias**: múltiplas entregas do mesmo evento ou entregas concorrentes resultam em exatamente uma transição `PENDING_PAYMENT → PAID`, `quantity` ingressos únicos e um e-mail. Cada entrega gera sua própria linha em `webhook_logs`.

**Tempo-alvo**: confirmação → Magic Link liberado em ≤ 10 s (SC-002); o polling de 2 s do checkout enxerga o status `PAID` assim que a transação confirma.

---

## 5. Autenticação

### 5.1 `POST /auth/login`

```json
{ "email": "operador1@exemplo.com", "password": "••••••••" }
```

**200**

```json
{
  "accessToken": "<jwt>",
  "expiresAt": "2027-03-21T11:00:00Z",
  "user": { "id": "…", "displayName": "Maria (Portaria 1)", "role": "DOOR_OPERATOR",
            "organizationId": "…", "events": [{ "id": "…", "slug": "favo-sonoro", "title": "Festival Favo Sonoro" }] }
}
```

- **401** `UNAUTHENTICATED` para credenciais inválidas (mensagem genérica). **429** acima de 10 tentativas/min por IP.
- `GET /auth/me` devolve o mesmo objeto `user`.

---

## 6. Painel do organizador (`ORGANIZER`, `PLATFORM_ADMIN`)

### 6.1 `GET /organizer/events/{eventId}/dashboard`

O painel faz polling a cada 3 s com `If-None-Match`; a resposta tem `ETag` e responde `304` quando nada mudou (defasagem máxima ≈ 5 s, SC-006).

**200**

```json
{
  "eventId": "…",
  "generatedAt": "2027-03-20T22:41:10Z",
  "revenue": {
    "grossCents": 482000,
    "platformFeeCents": 24100,
    "gatewayFeeCents": 4772,
    "organizerNetCents": 453128,
    "paidOrders": 142,
    "pendingOrders": 3
  },
  "lots": [
    { "lotId": "…", "name": "Lote Promo", "status": "SOLD_OUT", "priceCents": 1500,
      "capacity": 100, "available": 0, "sold": 100, "pendingHold": 0 },
    { "lotId": "…", "name": "1º Lote", "status": "ACTIVE", "priceCents": 2000,
      "capacity": 200, "available": 61, "sold": 136, "pendingHold": 3 }
  ],
  "courtesies": { "issued": 24 },
  "checkins": { "total": 310, "paid": 286, "courtesy": 24 },
  "door": { "sales": 18 },
  "totalEntries": 328,
  "alerts": { "openConflicts": 0, "latePayments": 0, "emailFailures": 1 }
}
```

- `grossCents` = total cobrado dos compradores em pedidos `PAID`; `organizerNetCents` = bruto − taxa da plataforma − tarifa do gateway (valores gravados no pedido).
- `totalEntries` = `checkins.total` + `door.sales`: o número que deve bater com as pulseiras entregues.

### 6.2 `GET /organizer/events/{eventId}/orders`

Query: `status`, `q` (nome, e-mail ou CPF), `emailStatus`, `limit` (≤ 100, padrão 50), `cursor`.

**200**

```json
{
  "items": [
    { "orderId": "…", "createdAt": "…", "status": "PAID", "buyerName": "Maria da Silva",
      "buyerEmailMasked": "m***@exemplo.com", "buyerCpfMasked": "***.456.789-**",
      "quantity": 2, "totalCents": 4000, "lotName": "1º Lote", "emailStatus": "FAILED", "accessToken": "Zk3p…" }
  ],
  "nextCursor": null
}
```

### 6.3 `POST /organizer/events/{eventId}/orders/{orderId}/resend-email`

Reenvia o e-mail transacional com o PDF (contingência). Aceita corpo opcional `{ "toEmail": "novo@exemplo.com" }` (corrige e-mail digitado errado; fica registrado).

**202** `{ "emailStatus": "NOT_SENT" }` (o envio é assíncrono; o status final aparece na listagem). **409** `INVALID_STATE` se o pedido não estiver `PAID`.

### 6.4 `POST /organizer/events/{eventId}/orders/{orderId}/resolve-late-payment`

Para pedidos `PAID_LATE`.

```json
{ "action": "ISSUE" }
```

ou

```json
{ "action": "MARK_REFUNDED", "note": "Estornado no painel do Mercado Pago em 10/01" }
```

- `ISSUE`: se o lote original tiver saldo ≥ quantidade, baixa estoque, pedido → `PAID`, emite ingressos e dispara e-mail → **200** com o pedido. Sem saldo → **409** `STOCK_UNAVAILABLE`.
- `MARK_REFUNDED`: pedido → `REFUNDED` (o estorno em si é feito no painel do gateway; o MVP não chama API de estorno).

### 6.5 Cortesias, Lista VIP e emissão manual

**`POST /organizer/events/{eventId}/tickets`**

```json
{
  "category": "ARTIST",
  "issuanceMode": "QR",
  "holders": [
    { "name": "João Baterista", "cpf": "12345678909", "email": "joao@exemplo.com" },
    { "name": "Ana Backstage", "cpf": null, "email": null }
  ],
  "note": "Banda X",
  "sendEmail": true
}
```

- `category` ∈ `COURTESY | ARTIST | STAFF | VIP | MANUAL` (`MANUAL` = emissão de contingência, exige `note`).
- `issuanceMode`: `QR` gera ingresso com Magic Link próprio (`accessToken`) e QR; `LIST_ONLY` inclui nome/CPF apenas na lista da portaria (encontrado por busca).
- Máximo de 50 `holders` por chamada.

**201**

```json
{
  "items": [
    { "ticketId": "…", "holderName": "João Baterista", "category": "ARTIST", "issuanceMode": "QR",
      "status": "VALID", "magicLink": "/ingresso/Hq7a…", "emailSent": true }
  ]
}
```

**`GET /organizer/events/{eventId}/tickets`** — query `category`, `status`, `q`, `limit`, `cursor`; lista ingressos pagos e não pagos, com `checkedInAt` e `checkedInByName`.

**`POST /organizer/events/{eventId}/tickets/{ticketId}/cancel`** — `{ "reason": "…" }` → **200**. **409** `INVALID_STATE` se já `CHECKED_IN`.

**`POST /organizer/events/{eventId}/tickets/{ticketId}/resend`** — reenvia o Magic Link/PDF de cortesia por e-mail (`toEmail` opcional).

### 6.6 Alertas de portaria

**`GET /organizer/events/{eventId}/checkin-alerts?status=open|all`**

```json
{
  "items": [
    { "id": 981, "result": "CONFLICT_DUPLICATE", "ticketId": "…", "holderName": "Maria da Silva",
      "deviceId": "portaria-2", "operatorName": "Carlos", "scannedAt": "2027-03-20T22:10:03Z",
      "firstCheckIn": { "at": "2027-03-20T22:09:41Z", "operatorName": "Maria", "deviceId": "portaria-1" },
      "acknowledgedAt": null }
  ]
}
```

**`POST /organizer/events/{eventId}/checkin-alerts/{id}/acknowledge`** → **200**.

---

## 7. Portaria PWA (`DOOR_OPERATOR`, `ORGANIZER`)

**Regras comuns**: todas as rotas recebem `deviceId` (identificador estável do aparelho, ex.: `portaria-1`) e `clientEventId` (UUID por ação). Resultados de negócio voltam em **HTTP 200** com campo `result`, para que o PWA distinga *resultado* (entrada negada) de *falha de rede* (timeout/5xx). O cliente aplica timeout de **2,5 s**; ao estourar, valida pelo snapshot local e enfileira (§7.7).

### 7.1 `GET /checkin/events/{eventId}/snapshot`

Snapshot completo e leve (≈ 500 linhas), pedido a cada 60 s com `If-None-Match`.

**200** (`ETag` presente; **304** se nada mudou)

```json
{
  "eventId": "…",
  "version": "W/\"8f3a1c\"",
  "generatedAt": "2027-03-20T22:00:00Z",
  "tickets": [
    { "id": "…", "qrTokenHash": "9c1f…sha256hex", "status": "VALID", "category": "PAID",
      "holderName": "Maria da Silva", "cpfMasked": "***.456.789-**",
      "checkedInAt": null, "checkedInByName": null },
    { "id": "…", "qrTokenHash": "02ab…", "status": "CHECKED_IN", "category": "ARTIST",
      "holderName": "João Baterista", "cpfMasked": "***.456.789-**",
      "checkedInAt": "2027-03-20T21:50:12Z", "checkedInByName": "Maria (Portaria 1)" }
  ],
  "totals": { "checkedInTickets": 310, "doorSales": 18, "totalEntries": 328 }
}
```

- O snapshot **não contém tokens em claro**: o PWA calcula `SHA-256` do QR lido (WebCrypto) e compara com `qrTokenHash`. CPF vem mascarado; a busca offline por CPF compara os dígitos 4 a 9 digitados.
- Ingressos `LIST_ONLY` entram no snapshot (têm `qrTokenHash`, mas são localizados por busca).

### 7.2 `POST /checkin/events/{eventId}/scans` — leitura de QR (baixa atômica)

```json
{ "qrToken": "q8Vd…", "deviceId": "portaria-1", "clientEventId": "7b0c…" }
```

Executa o `UPDATE … WHERE status = 'VALID'` (data-model §4.4) e registra `checkin_attempts`.

**200 — liberado**

```json
{
  "result": "ADMITTED",
  "ticket": { "id": "…", "holderName": "Maria da Silva", "category": "PAID", "index": 1 },
  "totals": { "checkedInTickets": 311, "doorSales": 18, "totalEntries": 329 },
  "replayed": false
}
```

**200 — já utilizado**

```json
{
  "result": "ALREADY_USED",
  "ticket": { "id": "…", "holderName": "Maria da Silva", "category": "PAID", "index": 1 },
  "firstCheckIn": { "at": "2027-03-20T22:09:41Z", "operatorName": "Maria (Portaria 1)", "deviceId": "portaria-1" },
  "replayed": false
}
```

**200 — outros resultados**: `{ "result": "NOT_FOUND" }` · `{ "result": "CANCELLED", "ticket": { … } }`.

Em duas leituras simultâneas do mesmo QR em dois aparelhos, apenas uma recebe `ADMITTED`. O servidor mantém SLA de p95 < 300 ms nesta rota.

### 7.3 `GET /checkin/events/{eventId}/search?q=`

`q` com ≥ 3 caracteres: se contiver só dígitos, busca por CPF (prefixo/igualdade); caso contrário, por nome (sem acento e sem diferenciar maiúsculas). Limite de 20 resultados.

**200**

```json
{
  "items": [
    { "ticketId": "…", "holderName": "João Baterista", "cpfMasked": "***.456.789-**", "category": "ARTIST",
      "issuanceMode": "QR", "status": "VALID", "checkedInAt": null, "checkedInByName": null }
  ]
}
```

### 7.4 `POST /checkin/events/{eventId}/tickets/{ticketId}/check-in` — check-in manual

Corpo: `{ "deviceId": "portaria-1", "clientEventId": "…" }`. Mesma regra e mesmos resultados de §7.2 (`ADMITTED | ALREADY_USED | CANCELLED`), com `source = MANUAL_SEARCH`.

### 7.5 `POST /checkin/events/{eventId}/door-sales` — Venda na Porta (+1 / −1)

```json
{ "delta": 1, "deviceId": "portaria-1", "clientEventId": "…" }
```

**200**

```json
{ "applied": true, "totals": { "checkedInTickets": 311, "doorSales": 19, "totalEntries": 330 }, "replayed": false }
```

**409** `DOOR_COUNT_BELOW_ZERO` se `delta = -1` com contador em 0.

### 7.6 `GET /checkin/events/{eventId}/totals`

Devolve `totals` (mesmo formato acima) mais `checkedInByCategory: { "PAID": 286, "COURTESY": 12, "ARTIST": 8, … }`. É o total consolidado para conferir com as pulseiras.

### 7.7 `POST /checkin/events/{eventId}/sync` — sincronização em lote (fila offline)

Enviado ao reconectar e a cada ciclo de 60 s se houver fila. Itens processados em ordem de `scannedAt`; cada item é idempotente por `(deviceId, clientEventId)`.

```json
{
  "deviceId": "portaria-2",
  "snapshotVersion": "W/\"8f3a1c\"",
  "items": [
    { "type": "CHECKIN", "clientEventId": "…", "qrToken": "q8Vd…", "scannedAt": "2027-03-20T22:10:03Z",
      "locallyValidated": true },
    { "type": "CHECKIN_MANUAL", "clientEventId": "…", "ticketId": "…", "scannedAt": "2027-03-20T22:11:20Z" },
    { "type": "DOOR_SALE", "clientEventId": "…", "delta": 1, "scannedAt": "2027-03-20T22:12:00Z" }
  ]
}
```

**200**

```json
{
  "results": [
    { "clientEventId": "…", "outcome": "APPLIED" },
    { "clientEventId": "…", "outcome": "CONFLICT_DUPLICATE",
      "firstCheckIn": { "at": "2027-03-20T22:09:41Z", "operatorName": "Maria (Portaria 1)", "deviceId": "portaria-1" },
      "alertId": 981 },
    { "clientEventId": "…", "outcome": "APPLIED" }
  ],
  "conflicts": 1,
  "totals": { "checkedInTickets": 330, "doorSales": 20, "totalEntries": 350 }
}
```

`outcome` ∈ `APPLIED | REPLAYED | CONFLICT_DUPLICATE | CONFLICT_UNKNOWN_TOKEN | CONFLICT_CANCELLED | REJECTED_BELOW_ZERO | REJECTED_INVALID`.

- **Conflito** (`CONFLICT_*`): a pessoa já entrou pela leitura offline, então o servidor **não desfaz** nada; grava `checkin_attempts` com `locally_validated = true`, mantém os dados da **primeira** leitura e abre alerta no painel (§6.6). O PWA exibe o conflito ao operador.
- `CONFLICT_UNKNOWN_TOKEN`: token não presente no servidor (ex.: ingresso emitido durante o apagão fora do snapshot).
- `scannedAt` do dispositivo é limitado a `now()` do servidor ao gravar `checked_in_at`.
- Lotes de até 200 itens por chamada; o cliente divide filas maiores.

**Comportamento do PWA (referência para o frontend)**

1. Leitura online: `POST /scans` com timeout de 2,5 s → mostra resultado e toca o som correspondente.
2. Timeout/queda: valida `SHA-256(qr)` contra o snapshot local. Se `VALID` e ainda não consumido localmente, mostra "Liberado (offline)", marca localmente como usado e enfileira. Se estiver `CHECKED_IN` no snapshot ou na fila local, mostra "Já utilizado". Se o token não existe no snapshot, mostra "Não encontrado offline — use a busca ou aguarde a rede".
3. Fila persistida em IndexedDB; envio em lote ao reconectar, com repetição segura por `clientEventId`.

---

## 8. Observabilidade

### 8.1 `GET /actuator/health`

Público e mínimo (sem detalhes), monitorado pelo UptimeRobot.

```json
{ "status": "UP" }
```

`/actuator/health/readiness` inclui o banco. Demais endpoints do Actuator ficam desabilitados em produção. Respostas HTTP 500 geram alerta imediato no Discord/Telegram (`ErrorAlertNotifier`), agregado por assinatura de erro (1 alerta/min).

---

## 9. Segurança e privacidade (resumo normativo)

- Tokens (`accessToken`, `qrToken`): 256 bits aleatórios, base64url. Nunca logados.
- CPF: validado no servidor; aparece completo apenas ao próprio comprador (por Magic Link, se necessário) e ao backend; painel e snapshot usam máscara.
- Credenciais do recebedor (token OAuth) ficam criptografadas (AES-GCM); a chave fica em variável de ambiente, fora do banco.
- Webhooks: assinatura verificada, corpo bruto persistido e reconsulta do pagamento no gateway antes de confirmar qualquer pedido.
- Todas as consultas de organizador/portaria filtram por `organization_id` do JWT e por `event_id` da rota.