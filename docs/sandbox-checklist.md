# Sandbox Checklist — R1 (Mercado Pago Split Pix)

**Feature**: `001-mvp-fasttique-pix`
**Source**: `specs/001-mvp-fasttique-pix/research.md` §3
**Runbook**: [`docs/sandbox-t012-runbook.md`](sandbox-t012-runbook.md) — step-by-step commands, tunnel helper and report script.
**Status**: ⏳ PENDING — requires manual validation in the Mercado Pago Sandbox.
**Blocking**: This checklist MUST be 100% green before implementing `MercadoPagoGateway` (T054) or deploying with real money.

> T012 is intentionally left open: it depends on external Mercado Pago Sandbox
> accounts, an HTTPS tunnel and a real external-bank payment. Record evidence
> below as each item is validated.

## 1. Prerequisites

- [ ] Mercado Pago test seller/organizer account (CPF/MEI + payout data)
- [ ] Mercado Pago test buyer account
- [ ] External bank account (Nubank, Inter, Itaú, BB, ...) to test settlement
- [ ] Marketplace application created in Developers > Suas integrações
- [ ] `MP_CLIENT_ID` and `MP_CLIENT_SECRET` configured
- [ ] Public HTTPS webhook URL (`cloudflared`/`ngrok` or staging)
- [ ] `MP_WEBHOOK_SECRET` configured

## 2. Validation checklist

- [ ] **OAuth Marketplace**: authorization code → access/refresh token; automatic refresh for the organizer linked to FastTique
- [ ] **Split Pix with `application_fee`**: `POST /v1/payments` with `payment_method_id: "pix"`, organizer OAuth token, `application_fee`, `external_reference`, `notification_url` (and `date_of_expiration` only for holds above the short-window threshold)
- [ ] **QR Code**: `status = pending` and `point_of_interaction.transaction_data.qr_code` / `qr_code_base64`
- [ ] **External payment (critical)**: paid from an external bank account; no internal-balance rejection; `application_fee` lands in FastTique; net settles to organizer D+0 (or documented D+1)
- [ ] **Webhook signature**: HMAC-SHA256 manifest `id:{data.id};request-id:{x-request-id};ts:{ts};`, constant-time comparison
- [ ] **Payment re-query**: `GET /v1/payments/{id}` → `approved`, matching `external_reference` and amount, `fee_details` available
- [ ] **Pix fee**: compare R$ 15/20/30 tickets; percentual (~0.99%–1.19%) without prohibitive fixed cost
- [ ] **Idempotency**: resend the same `payment.updated` 3× → 1 `PAID`, N unique tickets, 1 e-mail, 3 `webhook_logs` rows
- [ ] **Refund**: refund in Mercado Pago panel → `refunded`; order `REFUNDED`; `VALID` tickets → `CANCELLED`; alert if any `CHECKED_IN`

## 3. Acceptance criteria

- [ ] Pix created with `application_fee` and split on origin, no manual step
- [ ] Seller OAuth works and tokens are encrypted with `CRED_KEY`
- [ ] Authenticated webhook accepted and duplicates are idempotent
- [ ] D+0 settlement to organizer (or documented and accepted D+1)
- [ ] Percentual Pix fee compatible with R$ 15–30 tickets
- [ ] `fee_details` available for `gateway_fee_cents`

If any item fails: do NOT ship Mercado Pago as the primary gateway. Run the
equivalent Efí checklist (R1-B) and swap only the `PaymentGatewayPort` adapter.

## 4. Evidence log

Collect the sanitized report with:

```bash
bash infra/scripts/sandbox-order-report.sh <orderId|accessToken>
```

The report contains only ids, statuses, counts and amounts — do not paste buyer
CPF, e-mail or full gateway payloads.

| Date | Environment | Payment ID | Scenario | Result | Sanitized payload / report | Owner |
|---|---|---|---|---|---|---|
| _pending_ | Sandbox | — | — | — | — | — |

## 5. Plan B — Efí (R1-B)

| # | Item | Acceptance |
|---|---|---|
| R1-B.1 | Credentials | Sandbox + production `client_id`/`client_secret` |
| R1-B.2 | Pix with split | Native split via `identificadorConta`, no seller OAuth |
| R1-B.3 | Webhook | Origin/signature validation + payment re-query |
| R1-B.4 | Settlement | Documented D+0/D+1 accepted by the producer |
| R1-B.5 | Fee | Percentual compatible with R$ 15–30 tickets |
| R1-B.6 | Onboarding | CPF/MEI accepted with documented KYC |
