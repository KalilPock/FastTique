# Quickstart & Ambiente Local: FastTique MVP

**Feature**: `001-mvp-fasttique-pix`
**Target Pilot**: Festival Favo Sonoro (Paranaguá)
**Referências**: `plan.md`, `data-model.md`, `contracts/api-contracts.md`

> Este guia assume o monorepo definido no `plan.md` (`backend/`, `frontend/`, `infra/`). O backend roda em `http://localhost:8080` e o frontend Astro em `http://localhost:4321`.

---

## 1. Pré-requisitos

| Ferramenta | Versão | Verificação |
|---|---|---|
| Java (Temurin) | 21 | `java -version` |
| Maven | 3.9+ (ou `./mvnw`) | `mvn -version` |
| Node.js | 22 LTS | `node -v` |
| npm | 10+ | `npm -v` |
| Docker + Compose | 24+ | `docker compose version` |
| Supabase CLI (opcional) | 1.200+ | `supabase --version` |
| psql | 16 | `psql --version` |
| cloudflared **ou** ngrok | atual | `cloudflared --version` / `ngrok version` |

Contas necessárias:

- Mercado Pago Developers (aplicação Marketplace em Sandbox)
- Brevo (e-mail transacional)
- Supabase (projeto na nuvem ou ambiente local)

---

## 2. Variáveis de ambiente

Copie o exemplo do plano:

```bash
cp infra/.env.example infra/.env
```

Preencha `infra/.env` com os nomes exatos definidos no `plan.md`:

```dotenv
# Banco de dados (Supabase) — credenciais embutidas no JDBC URL
DB_URL=jdbc:postgresql://aws-0-<região>.pooler.supabase.com:5432/postgres?user=postgres.<project-ref>&password=<senha>&sslmode=require

# Segurança
JWT_SECRET=<openssl rand -base64 48>
CRED_KEY=<openssl rand -base64 32>

# Mercado Pago (MP_*)
MP_CLIENT_ID=<client-id-da-aplicação>
MP_CLIENT_SECRET=<client-secret-da-aplicação>
MP_WEBHOOK_SECRET=<segredo-do-webhook>
MP_NOTIFICATION_URL=https://<tunnel>/api/v1/webhooks/mercadopago
MP_OAUTH_REDIRECT_URI=https://<tunnel>/api/v1/payment/oauth/callback

# Brevo
BREVO_KEY=xkeysib-<sua-chave>

# Observabilidade / CORS
DISCORD_WEBHOOK=https://discord.com/api/webhooks/<id>/<token>
CORS_ORIGINS=http://localhost:4321
```

Opcional (se o `application.yml` não definir um remetente padrão):

```dotenv
BREVO_FROM_EMAIL=ingressos@seudominio.com
BREVO_FROM_NAME=FastTique Ingressos
```

Gere os segredos:

```bash
openssl rand -base64 48   # JWT_SECRET
openssl rand -base64 32   # CRED_KEY (32 bytes para AES-256)
```

> `MP_NOTIFICATION_URL` e `MP_OAUTH_REDIRECT_URI` são preenchidos após criar o túnel HTTPS (seção 7). Reinicie o backend sempre que alterá-los.
> O caminho `/api/v1/payment/oauth/callback` é um exemplo; use exatamente o endpoint de callback implementado no `MercadoPagoGateway` e cadastre o mesmo valor no painel do Mercado Pago.

### Frontend

O frontend usa a convenção pública do Astro para apontar para a API:

```bash
cat > frontend/.env <<'EOF'
PUBLIC_API_URL=http://localhost:8080/api/v1
EOF
```

> `PUBLIC_API_URL` é uma variável **do frontend** (Astro). O `.env` do backend/infra segue exatamente o `infra/.env.example` do `plan.md`.

---

## 3. Banco de dados (Supabase)

### Opção A — projeto na nuvem (recomendado para o piloto)

1. Crie um projeto em https://supabase.com/dashboard.
2. Em **Project Settings > Database**, copie a conexão **Session pooler** (porta `5432`).
3. Monte o `DB_URL` no formato JDBC:

```bash
export DB_URL="jdbc:postgresql://aws-0-<região>.pooler.supabase.com:5432/postgres?user=postgres.<project-ref>&password=<senha>&sslmode=require"
```

> Use o pooler em modo **session** (porta `5432`), não transaction (`6543`), para preservar `@Lock`/transações e o Flyway.

### Opção B — Supabase local (Docker)

```bash
supabase init
supabase start
supabase status
```

Use a `DB URL` exibida pelo CLI:

```bash
export DB_URL="jdbc:postgresql://127.0.0.1:54322/postgres?user=postgres&password=postgres"
```

Teste a conexão:

```bash
psql "postgresql://postgres.<project-ref>:<senha>@aws-0-<região>.pooler.supabase.com:5432/postgres?sslmode=require" -c "select version();"
```

---

## 4. Migrations Flyway

As migrations ficam em `backend/src/main/resources/db/migration/`:

```text
V1__schema.sql            # tabelas, constraints e índices
V2__guards_triggers.sql   # updated_at, snapshots imutáveis, webhook_logs append-only
V3__views.sql             # v_ticket_lot_status, v_lot_sales, v_event_dashboard
```

O Spring Boot aplica as migrations no startup (`spring.flyway.enabled=true`). Para rodar/inspecionar manualmente:

```bash
cd backend

./mvnw flyway:info -Dflyway.url="$DB_URL"

./mvnw flyway:migrate -Dflyway.url="$DB_URL"

# Apenas em desenvolvimento, se uma migration local foi editada após aplicada:
./mvnw flyway:repair -Dflyway.url="$DB_URL"
```

Valide tabelas e views:

```bash
psql "postgresql://postgres.<project-ref>:<senha>@aws-0-<região>.pooler.supabase.com:5432/postgres?sslmode=require" -c "\dt"
psql "postgresql://postgres.<project-ref>:<senha>@aws-0-<região>.pooler.supabase.com:5432/postgres?sslmode=require" -c "\dv"
```

Esperado:

- Tabelas: `organizations`, `events`, `ticket_lots`, `orders`, `tickets`, `webhook_logs`, `door_sale_entries`, `checkin_attempts`, `users`, `platform_settings`.
- Views: `v_ticket_lot_status`, `v_lot_sales`, `v_event_dashboard`.

---

## 5. Seed do Concierge (Favo Sonoro)

O seed de desenvolvimento fica em `backend/src/main/resources/db/seed/R__favo_sonoro_dev.sql` e roda no profile `dev`. Para aplicar manualmente:

```bash
psql "postgresql://postgres.<project-ref>:<senha>@aws-0-<região>.pooler.supabase.com:5432/postgres?sslmode=require" \
  -f backend/src/main/resources/db/seed/R__favo_sonoro_dev.sql
```

Crie organizador, operadores e vínculo das credenciais de split:

```bash
bash infra/scripts/seed-concierge.sh
```

O script imprime os e-mails/senhas iniciais (troque em produção).

---

## 6. Backend (Java 21 + Spring Boot 3)

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Health checks:

```bash
curl -s http://localhost:8080/actuator/health
# {"status":"UP"}

curl -s http://localhost:8080/actuator/health/readiness
# inclui o status do banco
```

Testes (JUnit 5 + Testcontainers; requer Docker):

```bash
./mvnw verify
```

Build do artefato:

```bash
./mvnw -DskipTests package
```

---

## 7. Frontend (Astro + Tailwind + React)

```bash
cd frontend
npm ci
npm run dev
```

Acesse:

- Página pública do evento: `http://localhost:4321/e/favo-sonoro`
- Magic Link do ingresso: `http://localhost:4321/ingresso/<accessToken>`
- Portaria (PWA): `http://localhost:4321/portaria`
- Painel do organizador: `http://localhost:4321/painel`
- Login: `http://localhost:4321/entrar`

Build e preview:

```bash
npm run build
npm run preview
```

Testes:

```bash
npm run test        # Vitest (ilhas + lógica offline)
npx playwright test # smoke mobile do checkout e da portaria
```

> A câmera exige **contexto seguro** (HTTPS) em celulares. `localhost` funciona no desktop; para testar no celular, use o túnel HTTPS da seção 8.

---

## 8. Túnel HTTPS para webhooks e câmera

O Mercado Pago exige URL pública HTTPS para o webhook. Escolha uma opção:

### cloudflared

```bash
cloudflared tunnel --url http://localhost:8080
```

Copie a URL `https://<aleatório>.trycloudflare.com` e configure:

```bash
export MP_NOTIFICATION_URL="https://<aleatório>.trycloudflare.com/api/v1/webhooks/mercadopago"
export MP_OAUTH_REDIRECT_URI="https://<aleatório>.trycloudflare.com/api/v1/payment/oauth/callback"
```

### ngrok

```bash
ngrok http 8080
```

Copie a URL `https://<aleatório>.ngrok-free.app` e configure:

```bash
export MP_NOTIFICATION_URL="https://<aleatório>.ngrok-free.app/api/v1/webhooks/mercadopago"
export MP_OAUTH_REDIRECT_URI="https://<aleatório>.ngrok-free.app/api/v1/payment/oauth/callback"
```

Reinicie o backend após alterar as variáveis. Teste o túnel:

```bash
curl -i https://<tunnel>/actuator/health
```

Para testar a câmera da portaria no celular, exponha também o frontend:

```bash
cloudflared tunnel --url http://localhost:4321
# ou: ngrok http 4321
```

> Em produção, o Caddy faz o HTTPS automático de `api.<domínio>` → `app:8080` (ver `infra/Caddyfile`).

---

## 9. Mercado Pago Sandbox (Split Pix)

1. Acesse https://www.mercadopago.com.br/developers/panel/app e crie uma aplicação **Marketplace**.
2. Copie `CLIENT_ID` e `CLIENT_SECRET` para `MP_CLIENT_ID`/`MP_CLIENT_SECRET`.
3. Em **Webhooks**, cadastre `https://<tunnel>/api/v1/webhooks/mercadopago`, evento `payment`, e copie o segredo para `MP_WEBHOOK_SECRET`.
4. Cadastre o `redirect_uri` de OAuth com a mesma URL de `MP_OAUTH_REDIRECT_URI` (HTTPS, idêntica nos dois lados).
5. Em **Test users**, crie um vendedor (organizador) e um comprador.
6. Faça o OAuth do vendedor uma vez no Concierge e guarde o `access_token` criptografado com `CRED_KEY`.
7. Gere um pedido de teste e pague o Pix com o usuário comprador.

Validação rápida do endpoint de webhook:

```bash
curl -i -X POST "https://<tunnel>/api/v1/webhooks/mercadopago" \
  -H "Content-Type: application/json" \
  -H "x-signature: ts=<ts>,v1=<hmac>" \
  -H "x-request-id: <uuid>" \
  -d '{"type":"payment","data":{"id":"<payment-id>"}}'
```

> Sem assinatura válida o backend responde `401 WEBHOOK_SIGNATURE_INVALID` e grava o log com `REJECTED_SIGNATURE`.

Checklist completo de aceite do gateway: `research.md` (R1).

---

## 10. Brevo (e-mail transacional)

1. Crie a conta em https://app.brevo.com.
2. Valide o domínio remetente (SPF, DKIM e DMARC).
3. Crie uma API key com permissão de e-mail transacional e preencha `BREVO_KEY`.
4. Se necessário, defina `BREVO_FROM_EMAIL` e `BREVO_FROM_NAME` (ou configure no `application.yml`).

Teste o envio:

```bash
curl -s -X POST https://api.brevo.com/v3/smtp/email \
  -H "api-key: $BREVO_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "sender": {"email": "ingressos@seudominio.com", "name": "FastTique Ingressos"},
    "to": [{"email": "seu@email.com"}],
    "subject": "Teste FastTique",
    "htmlContent": "<p>Ambiente local OK</p>"
  }'
```

---

## 11. Smoke test ponta a ponta

1. Abra `http://localhost:4321/e/favo-sonoro` e compre 1 ingresso no lote ativo.
2. Pague o Pix no Sandbox com a conta compradora.
3. Verifique:
   - `webhook_logs` com `processing_status = PROCESSED`;
   - pedido `PAID` e `quantity` ingressos em `tickets`;
   - Magic Link `/ingresso/<accessToken>` exibindo o QR;
   - PDF em `GET /api/v1/public/orders/<accessToken>/pdf`;
   - e-mail recebido via Brevo.
4. Faça login em `POST /api/v1/auth/login` e abra `GET /api/v1/organizer/events/<eventId>/dashboard`.
5. Abra a portaria em 2 celulares (ou 2 abas) e leia o mesmo QR:
   - a primeira leitura deve retornar `ADMITTED`;
   - a segunda deve retornar `ALREADY_USED` com horário e operador da primeira leitura.
6. Teste a busca por nome/CPF e o contador `+1`/`-1` de venda na porta (`POST /api/v1/checkin/events/<eventId>/door-sales`).
7. Simule offline (DevTools > Network > Offline), leia um QR do snapshot, reconecte e confira a sincronização em `POST /api/v1/checkin/events/<eventId>/sync`.

Endpoints úteis:

```text
GET  /actuator/health
GET  /actuator/health/readiness
GET  /api/v1/public/events/favo-sonoro
POST /api/v1/public/events/favo-sonoro/orders
GET  /api/v1/public/orders/{accessToken}
GET  /api/v1/public/orders/{accessToken}/pdf
POST /api/v1/auth/login
GET  /api/v1/organizer/events/{eventId}/dashboard
GET  /api/v1/checkin/events/{eventId}/snapshot
POST /api/v1/checkin/events/{eventId}/scans
POST /api/v1/checkin/events/{eventId}/door-sales
POST /api/v1/checkin/events/{eventId}/sync
POST /api/v1/webhooks/mercadopago
```

---

## 12. Troubleshooting

| Sintoma | Causa provável | Correção |
|---|---|---|
| `401 WEBHOOK_SIGNATURE_INVALID` | Manifesto/segredo errado ou corpo reserializado | Use o corpo bruto; confira `x-request-id`, `ts` e `MP_WEBHOOK_SECRET` |
| Webhook não chega | URL não pública/HTTPS ou backend parado | Verifique o túnel e `MP_NOTIFICATION_URL`; reinicie o backend |
| CORS bloqueado | Origem fora de `CORS_ORIGINS` | Inclua `http://localhost:4321` e a URL do túnel/Netlify |
| Flyway checksum mismatch | Migration editada após aplicada | `./mvnw flyway:repair -Dflyway.url="$DB_URL"` (dev) ou recrie o banco |
| `@Lock`/transação estranha | Pooler em modo transaction | Use o pooler **session** (`:5432`) |
| Câmera não abre no celular | Sem HTTPS | Use túnel HTTPS ou Netlify preview |
| E-mail não envia | Domínio não verificado/limite | Confira SPF/DKIM/DMARC e o painel do Brevo |
| Pix não confirma | Sandbox sem pagamento real | Pague com a conta compradora de teste |
| `flyway:info` não conecta | `DB_URL` sem credenciais/`sslmode` | Inclua `user`, `password` e `sslmode=require` na URL |

---

## 13. Encerrar o ambiente

```bash
# backend/frontend: Ctrl+C
supabase stop                                  # se usou Supabase local
docker compose -f infra/docker-compose.yml down # se usou o compose local
```

---

## 14. Próximos passos

- Executar o checklist **R1** de `research.md` antes de implementar o adaptador Mercado Pago.
- Preencher `docs/sandbox-checklist.md` com as evidências.
- Rodar `/speckit-tasks` para gerar as tarefas de implementação.
