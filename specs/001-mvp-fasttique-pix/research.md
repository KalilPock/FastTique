# Research: MVP Bilheteria Digital Pix-First (FastTique)

**Feature**: `001-mvp-fasttique-pix` | **Fase**: 0 (pesquisa) | **Data**: 2026-11-29 | **Status**: R1 bloqueante; R2–R5 em aberto

## 1. Objetivo

Registrar as decisões técnicas da Fase 0 e o checklist objetivo que deve ser executado **antes de implementar o adaptador de pagamento**. O único item bloqueante é o **R1 (Split Pix no Mercado Pago)**. Se R1 falhar, o plano B é a **Efí**, sem alterar o domínio (`PaymentGatewayPort`).

## 2. Decisões consolidadas

| # | Tema | Decisão | Observações |
|---|---|---|---|
| RD-01 | Banco de dados | **Supabase PostgreSQL 16**, conexão via pooler em modo **session** (`?sslmode=require`), usando apenas recursos padrão do Postgres (sem Auth/RLS/Realtime) | O plano gratuito pode pausar; na janela de vendas, usar plano pago ou manter o projeto ativo. Ver R2. |
| RD-02 | E-mail transacional | **Brevo** (API REST `/v3/smtp/email`) | Até 3 tentativas; falha não bloqueia o Magic Link. Ver R4. |
| RD-03 | Hold da reserva | **600 s (10 min)** por padrão, configurável por evento entre 300 e 1800 s | Igual à validade do Pix; `OrderExpirationJob` a cada 30 s devolve estoque. |
| RD-04 | Repasse da taxa | **`fee_pass_to_buyer = false` por padrão** | O organizador absorve os 5%; o comprador paga apenas o preço do lote. O toggle por evento/organizador permanece disponível. |
| RD-05 | Taxa da plataforma | **5% (`fee_percent_bps = 500`)** desde o piloto, com precedência `Evento > Organizador > Global` | Snapshot imutável no pedido; cálculo exclusivamente em Java (`FeeRuleResolver`/`FeeCalculator`). |
| RD-06 | Gateway primário | **Mercado Pago Marketplace** (OAuth do vendedor + `application_fee`) | Condicionado ao R1; **Efí** é o fallback. |
| RD-07 | Dinheiro | Sempre inteiros em **centavos**; percentual em **basis points** | Proibido `float`/`double` em qualquer camada. |
| RD-08 | Portaria | Online-first; timeout de **2,5 s**; snapshot a cada **60 s**; fila offline idempotente | Sem mudança em relação ao plano. |
| RD-09 | Autenticação | JWT HS256 com validade de **12 h**; sem refresh no MVP | Usuários criados no Concierge. |
| RD-10 | Migrations | `V1__schema.sql`, `V2__guards_triggers.sql`, `V3__views.sql` | Sem funções SQL de estoque/taxa; Java é a única implementação. |

## 3. R1 — Split Pix no Mercado Pago (BLOQUEANTE)

### 3.1 Pré-requisitos

- [ ] Conta Mercado Pago de teste (vendedor) com CPF/MEI e dados de recebimento.
- [ ] Conta Mercado Pago de teste (comprador) para pagar o Pix no Sandbox.
- [ ] Aplicação criada em **Developers > Suas integrações** (tipo Marketplace).
- [ ] `CLIENT_ID` e `CLIENT_SECRET` da aplicação.
- [ ] URL HTTPS pública para o webhook (túnel `cloudflared`/`ngrok` ou staging).
- [ ] `MP_WEBHOOK_SECRET` configurado.
- [ ] Variáveis `MP_*` no `.env` local.

### 3.2 Checklist de validação

| # | Item | Como validar | Critério de aceite | Evidência |
|---|---|---|---|---|
| R1.1 | OAuth do vendedor | Gerar `authorization_code` com `redirect_uri`, trocar por `access_token`/`refresh_token` e renovar | Token do vendedor obtido e renovável; `user_id` do vendedor retornado | Payload sanitizado + data |
| R1.2 | Criação de Pix com split | `POST /v1/payments` com token do vendedor, `payment_method_id=pix`, `transaction_amount`, `application_fee`, `external_reference`, `notification_url`, `date_of_expiration` | HTTP 201; `status=pending`; QR presente em `point_of_interaction.transaction_data.qr_code` e `qr_code_base64` | ID do pagamento + resposta |
| R1.3 | Valor e taxa | Conferir `transaction_amount` e `application_fee` na resposta | Valores iguais aos centavos do pedido, sem arredondamento inesperado | JSON da resposta |
| R1.4 | Webhook autenticado | Pagar o Pix com a conta compradora e receber `payment.updated` no túnel | Webhook recebido; `x-signature` validada (HMAC-SHA256, manifesto `id:...;request-id:...;ts:...;`) | Log do webhook + `webhook_logs` |
| R1.5 | Reconsulta do pagamento | `GET /v1/payments/{id}` com token do vendedor | `status=approved`; `external_reference` = orderId; valor confere | JSON |
| R1.6 | Split e liquidação | Verificar `fee_details`, `net_received_amount`, `money_release_date` e o crédito na conta do vendedor | Líquido do organizador = total − `application_fee` − tarifa MP; liquidação D+0 (ou D+1 documentado) | Extrato/relatório do MP |
| R1.7 | Tarifa Pix | Comparar a tarifa para ingressos de R$ 15, 20 e 30 | Percentual (~0,99%–1,19%), sem custo fixo que inviabilize a margem | Simulação/tarifas |
| R1.8 | Onboarding CPF/MEI | Criar recebedor de teste com CPF/MEI | Onboarding concluído sem bloqueio; requisitos de KYC documentados | Checklist do MP |
| R1.9 | Idempotência do webhook | Reenviar o mesmo `payment.updated` 3 vezes | 1 transição `PAID`, N ingressos únicos, 1 e-mail; `webhook_logs` com 3 linhas | Teste + logs |
| R1.10 | Estorno | Estornar no painel do MP e observar `refunded` | Pedido → `REFUNDED`; ingressos `VALID` → `CANCELLED`; alerta se `CHECKED_IN` | Log |

### 3.3 Critérios de aceite do R1

R1 é **aprovado** somente se todos os itens abaixo forem verdadeiros:

- [ ] Pix criado com `application_fee` e split na origem, sem etapa manual.
- [ ] Webhook autenticado aceito e duplicatas idempotentes.
- [ ] Liquidação D+0 na conta do organizador (ou D+1 documentado e aceito pelo produtor).
- [ ] Tarifa Pix percentual compatível com ingressos de R$ 15–30.
- [ ] `fee_details` disponível para gravar `gateway_fee_cents`.
- [ ] OAuth do vendedor funcional e token armazenável de forma criptografada (`CRED_KEY`).

Se qualquer item falhar, **não implementar** o adaptador Mercado Pago como primário: executar o checklist equivalente na Efí (R1-B) e trocar o adaptador.

### 3.4 Plano B — Efí

| # | Item | Critério de aceite |
|---|---|---|
| R1-B.1 | Credenciais | `client_id`/`client_secret` de Sandbox e produção |
| R1-B.2 | Pix com split | Cobrança Pix com `split` para o recebedor (CPF/CNPJ) |
| R1-B.3 | Webhook | Validação de origem/assinatura e reconsulta do pagamento |
| R1-B.4 | Liquidação | D+0/D+1 documentado e aceito pelo produtor |
| R1-B.5 | Tarifa | Percentual compatível com ingressos de R$ 15–30 |
| R1-B.6 | Onboarding | CPF/MEI aceito com KYC documentado |

## 4. R2–R5 (não bloqueantes)

| # | Tema | Status | Próximo passo |
|---|---|---|---|
| R2 | Supabase vs. Neon | **Decidido: Supabase** (pooler session) | Confirmar plano pago durante a janela de vendas; testar pausa/retomada |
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

Registrar em `docs/sandbox-checklist.md` (a criar na implementação): data, ambiente, IDs de pagamento, payloads sanitizados, links de relatórios e responsável. O checklist R1 deve estar **100% verde** antes de qualquer deploy com dinheiro real.
