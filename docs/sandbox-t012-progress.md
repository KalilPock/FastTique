# T012 — Estado da execução (pausa em 2026-12-18)

Nota de handoff para retomar a validação manual do Sandbox Mercado Pago (R1).
**Nada foi marcado como concluído em `docs/sandbox-checklist.md`**: a execução
parou antes da criação do primeiro Pix de teste.

## Onde paramos

- **Etapa atual:** runbook `docs/sandbox-t012-runbook.md`, seção 4 (criar pedido
  e gerar o Pix). A seção 3 (OAuth) está tecnicamente concluída, mas o checkout
  ainda falha com `GATEWAY_UNAVAILABLE` (HTTP 502).
- **Bloqueio:** o Mercado Pago recusa `POST /v1/payments` com HTTP 500 e corpo:
  `fill and validate error list: user_allowed_only_in_test` (o erro real é um
  400 interno).
- **Causa diagnosticada:** no Sandbox, com token de teste, o `payer.email` da
  cobrança precisa ser o e-mail de um **usuário de teste do tipo comprador**.
  Estávamos enviando `sandbox@example.com`, que não é usuário de teste. Testar
  com o e-mail do próprio vendedor de teste também falhou.
- **Blocker do usuário:** o painel do Mercado Pago não exibe/fornece o e-mail da
  conta de teste comprador. É preciso descobrir como obter esse e-mail (lista de
  test users na página de Developers ou criação de test user via API/console)
  antes de prosseguir.

## O que já está pronto

- **Credenciais:** `infra/.env` (não versionado) configurado com
  `PAYMENT_MODE=mercadopago`, `MP_CLIENT_ID`, `MP_CLIENT_SECRET`,
  `MP_WEBHOOK_SECRET`, `MP_NOTIFICATION_URL`, `MP_OAUTH_REDIRECT_URI`.
  `MP_TEST_TOKEN=true` foi adicionado localmente (NÃO copiar para produção).
- **OAuth:** conectado para a organização `Produtora Favo Sonoro (dev)`,
  conta Mercado Pago `3947673100`. Usuário confirmado via `GET /users/me`:
  `site_id=MLB`, `country_id=BR`, tags `test_user`, `user_product_seller`,
  `accessToken` com prefixo `TEST-` (token de teste; valor não fica neste
  documento). `gateway_credentials_enc` está preenchido no PostgreSQL,
  `gateway_onboarded_at = 2026-12-18T14:52:37Z` e expiração do token em
  `2027-06-16T14:52:37Z`.
- **Túnel:** Pinggy em `https://melhp-200-201-116-164.free.pinggy.net`
  (iniciado ~11:14, expira ~12:14). O callback
  `https://melhp-200-201-116-164.free.pinggy.net/api/v1/payment/oauth/callback`
  foi cadastrado no painel da aplicação Mercado Pago. **Ao retomar, o túnel
  provavelmente estará expirado**: gere outro, atualize `MP_NOTIFICATION_URL` e
  `MP_OAUTH_REDIRECT_URI` em `infra/.env` e espelhe as URLs no painel do MP.
- **Stack local:** backend em `PAYMENT_MODE=mercadopago` na porta `8081`
  (perfil `dev`, jar em `backend/target/`, log `/tmp/opencode/backend-mp.log`,
  pid `/tmp/opencode/backend-mp.pid`), frontend dev na `4321`, PostgreSQL no
  container `infra-postgres-1`.
- **Pedidos de diagnóstico:** `9e29a629-4c2f-4446-be54-56a6a676b732` e uma
  segunda tentativa falharam com `GATEWAY_UNAVAILABLE`; o primeiro está
  `CANCELLED` e o estoque foi devolvido. Será necessário criar um pedido novo
  depois de corrigir o payer.

## Alterações de código ainda não commitadas

Commit anterior: `6328498`.

- `backend/src/main/java/br/com/fasttique/payment/mercadopago/MercadoPagoOAuthClient.java`
  — flag `testToken`; quando ativa envia `test_token=true` no `POST /oauth/token`
  (corrige o token live que causava rejeição de test users).
- `backend/src/main/java/br/com/fasttique/payment/mercadopago/MercadoPagoGateway.java`
  — campo `testPayerEmail`; quando definido, sobrescreve o e-mail do comprador
  na cobrança (vazio em produção).
- `backend/src/main/resources/application.yml`
  — `app.mercado-pago.test-token: ${MP_TEST_TOKEN:false}` e
  `app.mercado-pago.test-payer-email: ${MP_TEST_PAYER_EMAIL:}`.
- `backend/src/test/java/br/com/fasttique/payment/MercadoPagoOAuthClientTest.java`
  e `MercadoPagoGatewayTest.java` — cobertura das duas flags.
- `infra/.env.example` — documenta `MP_TEST_TOKEN` e `MP_TEST_PAYER_EMAIL`
  (ambas vazias/false por padrão).
- Testes direcionados: `MercadoPagoOAuthClientTest` (3) e
  `MercadoPagoGatewayTest` (8) passando, 11 testes, 0 falhas.

## Próximo passo ao retomar

1. Descobrir o e-mail do usuário de teste **comprador** (conta diferente do
   vendedor `test_user_89...@testuser.com`) — tentar criar/listar via
   `POST https://api.mercadopago.com/users/test` com as credenciais da
   aplicação ou pela tela de test users do painel de Developers.
2. Definir `MP_TEST_PAYER_EMAIL=<email do comprador>` em `infra/.env`, gerar
   novo túnel se necessário e reiniciar o backend com o jar atualizado.
3. Criar novo pedido via `POST /api/v1/public/events/favo-sonoro/orders`,
   confirmar `201`/PENDING_PAYMENT com `pix.copyPaste` e então seguir o runbook
   nas seções 5–9 (pagamento externo, evidência, idempotência, estorno e
   atualização de `docs/sandbox-checklist.md`).

## Referências

- Runbook: `docs/sandbox-t012-runbook.md`
- Checklist: `docs/sandbox-checklist.md`
- Evidência sanitizada: `infra/scripts/sandbox-order-report.sh`
