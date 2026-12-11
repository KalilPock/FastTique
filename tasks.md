# FastTique — Plano de correção P0/P1

Ordem de execução: P0.1 → P0.6. Não iniciar P1 antes de concluir e validar todo o P0.

## P0 — bloqueadores de produção

- [x] **P0.1 — Fail-closed de configuração e remoção de dev tools em prod**
  - Arquivos: `backend/src/main/resources/application.yml`, `backend/src/main/resources/application-prod.yml`, `backend/src/main/java/br/com/fasttique/common/config/ProductionConfigurationValidator.java` (novo), `backend/src/main/java/br/com/fasttique/payment/mock/DevMockPaymentController.java`, `infra/.env.example`, `infra/.env`.
  - Objetivo: em produção, exigir `PAYMENT_MODE=mercadopago`, credenciais MP completas, `MP_WEBHOOK_SECRET`, `CRED_KEY`/`JWT_SECRET` fortes, URLs públicas HTTPS e CORS sem localhost; impedir o endpoint `/api/v1/public/dev` no profile `prod`.
  - Validação: boot com profile `prod` e env incompleto falha com mensagem clara; boot com `DEPLOYMENT_ENV=local` continua funcional para desenvolvimento; `DevMockPaymentController` não é registrado em `prod`; testes existentes continuam verdes.

- [x] **P0.2 — Corrigir `date_of_expiration` do Pix no Mercado Pago**
  - Arquivos: `backend/src/main/java/br/com/fasttique/payment/mercadopago/MercadoPagoGateway.java`, `backend/src/test/java/br/com/fasttique/payment/MercadoPagoGatewayTest.java` (novo).
  - Objetivo: nunca enviar `date_of_expiration` abaixo do mínimo de 30 min do MP; omitir o campo quando a reserva for curta (default `holdSeconds=600`) e enviar apenas quando houver folga segura.
  - Validação: teste de payload garante ausência de `date_of_expiration` para expiração de 10 min e presença para 40 min; criação de Pix com `holdSeconds=600` não é rejeitada por expiração curta.

- [x] **P0.3 — Implementar OAuth e refresh do Mercado Pago**
  - Arquivos: `backend/src/main/java/br/com/fasttique/payment/mercadopago/MercadoPagoOAuthClient.java` (novo), `MercadoPagoOAuthController.java` (novo), `MercadoPagoOAuthStateService.java` (novo), `MercadoPagoCredentialService.java` (novo), `MercadoPagoCredentials.java` (novo), `backend/src/main/java/br/com/fasttique/common/config/SecurityConfig.java`, `backend/src/main/java/br/com/fasttique/sales/service/CheckoutService.java`, `backend/src/main/java/br/com/fasttique/payment/webhook/WebhookIngestionService.java`, `backend/src/main/resources/application.yml`, `infra/.env.example`.
  - Objetivo: expor início do OAuth autenticado, callback público com `state` assinado, troca de `authorization_code`, persistência criptografada de access/refresh/expiração, refresh automático antes de criar Pix e de consultar pagamento.
  - Validação: `state` inválido/expirado é rejeitado; callback troca código e salva credencial criptografada; token expirado é renovado antes de uso; organização sem credencial retorna `GATEWAY_UNAVAILABLE` claro em vez de chamar o MP com token nulo.

- [x] **P0.4 — Idempotência, timeouts e timeout sem compensação indevida**
  - Arquivos: `backend/src/main/java/br/com/fasttique/payment/mercadopago/MercadoPagoClient.java`, `MercadoPagoGateway.java`, `backend/src/main/java/br/com/fasttique/sales/service/CheckoutService.java`, `backend/src/test/java/br/com/fasttique/payment/MercadoPagoGatewayTest.java`, `backend/src/test/java/br/com/fasttique/sales/CheckoutReservationIT.java`.
  - Objetivo: enviar `X-Idempotency-Key` estável por pedido, configurar connect/read timeouts no cliente MP e não cancelar/devolver estoque quando o resultado do gateway for desconhecido por timeout de I/O.
  - Validação: WireMock confirma header de idempotência e timeouts; simulação de timeout em `CheckoutService` mantém pedido `PENDING_PAYMENT` (sem compensação) e retorna `GATEWAY_UNAVAILABLE`; falha HTTP definitiva continua compensando estoque.

- [x] **P0.5 — Registrar PWA e proteger rotas dinâmicas no service worker**
  - Arquivos: `frontend/astro.config.mjs`, `frontend/src/layouts/BaseLayout.astro`, `frontend/src/pages/index.astro`.
  - Objetivo: garantir `<link rel="manifest">` e registro de `/registerSW.js` em todas as páginas de produção e impedir que `navigateFallback` responda `/ingresso/*` e `/e/*` com a landing page.
  - Validação: `npm run build` gera HTML com manifest e `registerSW.js`; `dist/sw.js` contém `navigateFallbackDenylist` para `/ingresso/`, `/e/`, `/painel/` e `/portaria/`; deep link `/ingresso/<token>` não é servido pelo fallback `/`.

- [x] **P0.6 — Endurecer infraestrutura OCI**
  - Arquivos: `infra/docker-compose.yml`, `infra/Caddyfile`, `infra/.env.example`, `backend/Dockerfile`, `backend/src/main/resources/application-prod.yml`.
  - Objetivo: publicar PostgreSQL apenas em loopback e sem senha default, habilitar portas 80/443 no Caddy, garantir `wget` no healthcheck/deploy e habilitar graceful shutdown.
  - Validação: `docker compose config` válido; Postgres mapeado para `127.0.0.1` e senha obrigatória; Caddy com 80/443; imagem contém `wget`; backend com `server.shutdown=graceful` e `stop_grace_period`.

## P1 — altos (não executar antes do P0)

- [x] **P1.7 — Reconciliação ativa de pagamentos**
  - Arquivos: `backend/src/main/java/br/com/fasttique/sales/repository/OrderRepository.java`, novo job/serviço de reconciliação, `WebhookIngestionService.java`, testes.
  - Objetivo: consultar periodicamente pedidos pendentes no gateway e recuperar webhooks perdidos/atrasados, com fallback por `external_reference`.
  - Validação: pedido pendente sem webhook é confirmado após execução do job; execução repetida é idempotente; pedido pago tarde segue para `PAID_LATE`.

- [x] **P1.8 — Corrigir cálculo do líquido do organizador**
  - Arquivos: `MercadoPagoGateway.java`, testes de pagamento.
  - Objetivo: usar `transaction_details.net_received_amount` ou filtrar `fee_details` por `fee_payer`, sem descontar taxas pagas pelo comprador.
  - Validação: fixtures com `fee_payer= buyer` e `seller` produzem o líquido correto do organizador.

- [x] **P1.9 — Limitar corpo do webhook antes de ler**
  - Arquivos: `WebhookController.java`, `WebhookIngestionService.java`, testes.
  - Objetivo: rejeitar `Content-Length` acima de 64 KB e ler via stream limitado, sem `readAllBytes()` ilimitado.
  - Validação: request acima do limite retorna 400 sem alocar o corpo inteiro; request válido continua processando.

- [x] **P1.10 — Retenção e redação de `webhook_logs`**
  - Arquivos: nova migration Flyway, `WebhookLogService.java`, job de expurgo, testes.
  - Objetivo: não persistir headers sensíveis, limitar retenção de payload bruto por redação (sem deletar, pois a tabela é append-only) e permitir expurgo periódico do payload.
  - Validação: headers sensíveis ausentes; payloads antigos são redigidos e o registro permanece auditável; webhook recente mantém o payload.

- [x] **P1.11 — Idempotência offline por dispositivo persistente e escrita atômica**
  - Arquivos: `frontend/src/components/portaria/PortariaApp.tsx`, `frontend/src/lib/offline/db.ts`, testes.
  - Objetivo: persistir `deviceId` em `localStorage` e tornar `isConsumed` + `markConsumed` + enqueue uma operação atômica.
  - Validação: reload mantém o mesmo device e não gera conflito falso; dois scans concorrentes do mesmo QR não enfileiram duplicatas.

- [x] **P1.12 — Tratar violação de unicidade no check-in**
  - Arquivos: `CheckInService.java`, `OfflineSyncService.java`, testes.
  - Objetivo: tratar conflito de `(device_id, client_event_id)` com `INSERT ... ON CONFLICT DO NOTHING` (equivalente a capturar `DataIntegrityViolationException`, sem envenenar a transação) e responder replay/ALREADY_USED em vez de 500.
  - Validação: duas requisições concorrentes com mesmo `clientEventId` retornam sucesso idempotente.

- [x] **P1.13 — Debounce e estabilidade do scanner**
  - Arquivos: `frontend/src/components/portaria/Scanner.tsx`, `PortariaApp.tsx`, testes.
  - Objetivo: estabilizar `onScan` e adicionar cooldown para evitar múltiplas leituras e reinício da câmera a cada render.
  - Validação: callback estável não reinicia a câmera; QR fixo produz uma leitura por janela de cooldown.

- [x] **P1.14 — CORS/prod URLs e rota dinâmica de eventos**
  - Arquivos: `CorsConfig.java`, `application-prod.yml`, `infra/.env.example`, `frontend/src/pages/e/[slug].astro`, `frontend/netlify.toml`, `frontend/public/_redirects`, testes.
  - Objetivo: normalizar origins, eliminar defaults localhost em produção e permitir eventos novos sem rebuild/404.
  - Validação: origin com barra final funciona; evento criado após deploy resolve `/e/<slug>`; build de produção não contém localhost em URLs públicas.

## Pós-P0

- [x] Rodar `./mvnw test` no backend.
- [x] Rodar `npm run build` no frontend.
