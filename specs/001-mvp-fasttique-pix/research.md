# Technical Research & Architectural Decisions: FastTique MVP

**Feature**: `001-mvp-fasttique-pix`
**Date**: 2026-11-29
**Status**: R1 bloqueante; R2–R5 em aberto

## 1. Decisões Técnicas do Plano (D1–D6)

| # | Decisão | Implementação no MVP | Impacto |
|---|---|---|---|
| **D1** | Monólito modular, pacote por funcionalidade, `port/adapter` apenas em `payment` | Pacotes `catalog`, `sales`, `payment`, `ticketing`, `notification`, `checkin`, `organizer`, `auth`, `ops`; `PaymentGatewayPort` isola Mercado Pago/Efí | Menos complexidade operacional; troca de gateway sem tocar no domínio |
| **D2** | Maven como build | `backend/pom.xml` + `./mvnw`; CI executa `mvn verify` | Padrão do ecossistema Spring; menor fricção no GitHub Actions |
| **D3** | Mercado Pago como gateway do piloto (Efí como plano B) | `MercadoPagoGateway` com OAuth do vendedor + `application_fee`; webhook `x-signature` (HMAC-SHA256); Sandbox | Split na origem; condicionado à aprovação do R1 |
| **D4** | Pedido pertence a **um único lote** | `orders.ticket_lot_id` obrigatório; preço e estoque vêm do lote efetivamente reservado; sem divisão entre lotes | Evita cobrança com preço de lote esgotado na virada |
| **D5** | Status do lote **calculado** (view), nunca armazenado | `v_ticket_lot_status`: `ACTIVE` = 1º lote por `sequence_order` com saldo > 0 e prazo válido; anteriores `SOLD_OUT`; posteriores `UPCOMING` | Sem job de virada e sem janela de inconsistência |
| **D6** | Estoque baixado na **reserva** (hold de 10 min); job a cada 30 s devolve estoque expirado | `ReservationService` baixa `available_stock`; `OrderExpirationJob` (`@Scheduled` 30 s) marca `EXPIRED` e devolve o saldo | Cumpre FR-004 e o edge case de Pix expirado |

## 2. Demais decisões consolidadas

| # | Tema | Decisão | Observações |
|---|---|---|---|
| D7 | Pagamento após expiração | Pedido `PAID_LATE` + revisão manual | Nunca viola o estoque total |
| D8 | Webhook | Só carrega o ID; o backend reconsulta o pagamento no gateway e confere valor/`external_reference` | Fonte de verdade é o gateway |
| D9 | Chamada ao gateway | Fora da transação de reserva; falha → `CANCELLED` + devolução do estoque | Evita lock preso em HTTP externo |
| D10 | Snapshot da portaria | Hash SHA-256 do token + CPF mascarado | Celular perdido não vaza tokens utilizáveis nem CPFs completos |
| D11 | Anti-acúmulo | Máx. 6 ingressos/pedido; máx. 2 pedidos pendentes por CPF/evento; rate limit por IP | Protege lotes promocionais de reservas não pagas |
| D12 | Autenticação | JWT HS256 (12 h); sem refresh no MVP | Usuários criados no Concierge |
| D13 | E-mail | Brevo REST, até 3 tentativas, status por pedido | Falha não bloqueia o Magic Link |
| RD-01 | Banco de dados | **Supabase PostgreSQL 16**, pooler em modo **session** (`?sslmode=require`) | Plano gratuito pode pausar; usar plano pago na janela de vendas |
| RD-02 | Repasse da taxa | **`fee_pass_to_buyer = false` por padrão** | O organizador absorve os 5%; toggle por evento/organizador permanece disponível |
| RD-03 | Hold da reserva | **600 s (10 min)**, configurável entre 300 e 1800 s | Sincronizado com `date_of_expiration` do Pix |
| RD-04 | Migrations | `V1__schema.sql`, `V2__guards_triggers.sql`, `V3__views.sql` | `V3__views.sql` contém **apenas views** (`v_ticket_lot_status`, `v_lot_sales`, `v_event_dashboard`); o cálculo de taxas e a reserva/liberação de estoque são 100% Java, com `@Transactional` + `@Lock(PESSIMISTIC_WRITE)` |

## 3. R1 — Split Pix no Mercado Pago (BLOQUEANTE)

Executar este checklist no **Sandbox** e, quando possível, com uma transação real de R$ 1,00 entre duas contas distintas, **antes de implementar o adaptador de pagamento**.

### 3.1 Pré-requisitos

- [ ] Conta Mercado Pago de teste (vendedor/organizador) com CPF/MEI e dados de recebimento.
- [ ] Conta Mercado Pago de teste (comprador) para pagar o Pix.
- [ ] Conta bancária externa (Nubank, Inter, Itaú, BB etc.) para testar a liquidação fora do saldo interno do Mercado Pago.
- [ ] Aplicação **Marketplace** criada em Developers > Suas integrações.
- [ ] `MP_CLIENT_ID` e `MP_CLIENT_SECRET` da aplicação.
- [ ] URL HTTPS pública para o webhook (`cloudflared`/`ngrok` ou staging).
- [ ] `MP_WEBHOOK_SECRET` configurado.

### 3.2 Checklist de validação

- [ ] **OAuth Marketplace:** gerar `authorization_code` com o `redirect_uri` cadastrado, trocar por `access_token`/`refresh_token` e confirmar a renovação automática do token do organizador (Favo Sonoro) vinculado à aplicação FastTique.
- [ ] **Split Pix com `application_fee`:** criar cobrança via `POST /v1/payments` com `payment_method_id: "pix"`, usando o `access_token` OAuth do organizador e enviando `application_fee` (5% em reais/centavos), `external_reference` (orderId), `notification_url` e `date_of_expiration`.
- [ ] **QR Code:** confirmar `status = pending` e presença de `point_of_interaction.transaction_data.qr_code` e `qr_code_base64`.
- [ ] **Pagamento externo (ponto crítico):** pagar o QR Code a partir de uma conta bancária externa e confirmar que:
  1. O pagamento não é rejeitado por regra de saldo interno.
  2. A comissão da plataforma (`application_fee`) cai integralmente na conta Mercado Pago do FastTique.
  3. O valor líquido (`total − application_fee − tarifa_mp`) cai na conta Mercado Pago do organizador com liquidação **D+0** (ou D+1 documentado e aceito pelo produtor).
- [ ] **Assinatura do webhook (`x-signature`):** validar localmente o HMAC-SHA256 com o manifesto `id:{data.id};request-id:{x-request-id};ts:{ts};` e a chave secreta configurada no painel de Webhooks; comparar em tempo constante.
- [ ] **Reconsulta do pagamento:** `GET /v1/payments/{id}` com o token do vendedor; confirmar `status = approved`, `external_reference = orderId`, valor pago igual ao total do pedido e `fee_details` disponível para gravar `gateway_fee_cents`.
- [ ] **Tarifa Pix:** comparar a tarifa para ingressos de R$ 15, 20 e 30; exigir percentual (~0,99%–1,19%) sem custo fixo que inviabilize a margem.
- [ ] **Idempotência:** reenviar o mesmo `payment.updated` 3 vezes; confirmar 1 transição `PAID`, N ingressos únicos, 1 e-mail e 3 linhas em `webhook_logs`.
- [ ] **Estorno:** estornar no painel do Mercado Pago e confirmar `refunded`; pedido → `REFUNDED`; ingressos `VALID` → `CANCELLED`; alerta se houver `CHECKED_IN`.

### 3.3 Critérios de aceite

R1 é **aprovado** somente se todos os itens abaixo forem verdadeiros:

- [ ] Pix criado com `application_fee` e split na origem, sem etapa manual.
- [ ] OAuth do vendedor funcional e token armazenável de forma criptografada (`CRED_KEY`).
- [ ] Webhook autenticado aceito e duplicatas idempotentes.
- [ ] Liquidação D+0 na conta do organizador (ou D+1 documentado e aceito).
- [ ] Tarifa Pix percentual compatível com ingressos de R$ 15–30.
- [ ] `fee_details` disponível para gravar `gateway_fee_cents`.

Se qualquer item falhar, **não implementar** o Mercado Pago como gateway primário: executar o checklist equivalente na **Efí** (R1-B) e trocar apenas a implementação de `PaymentGatewayPort`, sem alterar o domínio.

### 3.4 Plano B — Efí

| # | Item | Critério de aceite |
|---|---|---|
| R1-B.1 | Credenciais | `client_id`/`client_secret` de Sandbox e produção |
| R1-B.2 | Pix com split | Cobrança Pix com split nativo via `identificadorConta`, sem exigir OAuth do recebedor |
| R1-B.3 | Webhook | Validação de origem/assinatura e reconsulta do pagamento |
| R1-B.4 | Liquidação | D+0/D+1 documentado e aceito pelo produtor |
| R1-B.5 | Tarifa | Percentual compatível com ingressos de R$ 15–30 |
| R1-B.6 | Onboarding | CPF/MEI aceito com KYC documentado |

## 4. R2–R5 (não bloqueantes)

| # | Tema | Status | Próximo passo |
|---|---|---|---|
| R2 | Supabase vs. Neon | **Decidido: Supabase** (pooler session) | Confirmar plano pago na janela de vendas; testar pausa/retomada |
| R3 | `qr-scanner` em Safari iOS/Chrome Android | Em aberto | Testar leitura em baixa luz e modo standalone; medir latência |
| R4 | Limites do Brevo e SPF/DKIM/DMARC | Em aberto | Validar domínio remetente e limite diário do plano |
| R5 | Capacidade A1 na OCI | Em aberto | Provisionar cedo; avaliar Pay As You Go dentro do Always Free |

## 5. Riscos e mitigações

| Risco | Impacto | Mitigação |
|---|---|---|
| MP não oferece Pix com `application_fee` no Sandbox | Bloqueia R1 | Validar cedo; fallback Efí |
| Liquidação não é D+0 para CPF/MEI | Fluxo de caixa do produtor | Documentar prazo real e comunicar ao produtor |
| Supabase gratuito pausa | Indisponibilidade na abertura | Plano pago na janela; monitoramento |
| Brevo bloqueia o domínio | Ingressos sem e-mail | Magic Link na tela + reenvio pelo painel |
| Webhook sem HTTPS | Pagamentos não confirmam | Caddy/HTTPS obrigatório; túnel no dev |

## 6. Evidências

Registrar em `docs/sandbox-checklist.md`: data, ambiente, IDs de pagamento, payloads sanitizados, links de relatórios e responsável. O checklist R1 deve estar **100% verde** antes de qualquer deploy com dinheiro real.
