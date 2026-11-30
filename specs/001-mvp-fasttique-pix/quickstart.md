# Quickstart: Ambiente Local (FastTique MVP)

**Feature**: `001-mvp-fasttique-pix` | **Objetivo**: subir backend (Java 21/Spring Boot), frontend (Astro), PostgreSQL (Supabase), rodar migrations Flyway, configurar Brevo e expor o webhook do Mercado Pago via túnel HTTPS.

> Este guia assume a estrutura do `plan.md` (`backend/`, `frontend/`, `infra/`). Os comandos abaixo são o alvo da implementação; ajuste os caminhos se o monorepo for criado com outro nome.

## 1. Pré-requisitos

| Ferramenta | Versão | Verificação |
|---|---|---|
| Java (Temurin) | 21 | `java -version` |
| Maven | 3.9+ | `mvn -version` |
| Node.js | 22 LTS | `node -v` |
| npm | 10+ | `npm -v` |
| Docker + Compose | 24+ | `docker compose version` |
| Supabase CLI (opcional) | 1.200+ | `supabase --version` |
| cloudflared **ou** ngrok | atual | `cloudflared --version` / `ngrok version` |
| psql | 16 | `psql --version` |

Contas necessárias:

- Mercado Pago Developers (Sandbox/Marketplace)
- Brevo (e-mail transacional)

## 2. Clonar e preparar variáveis

```bash
git clone <repo-url> fasttique
cd fasttique
cp infra/.env.example infra/.env
```

Edite `infra/.env` (ou exporte no shell) com:

```dotenv
# Banco (Supabase)
DB_URL=jdbc:postgresql://<host>:5432/postgres?user=<user>&password=<password>&sslmode=require
DB_USER=<user>
DB_PASSWORD=<password>

# Segurança
JWT_SECRET=<openssl rand -base64 48>
CRED_KEY=<openssl rand -base64 32>

# Frontend
CORS_ORIGINS=http://localhost:4321

# Brevo
BREVO_API_KEY=xkeysib-...
BREVO_FROM_EMAIL=no-reply@seudominio.com
BREVO_FROM_NAME=FastTique

# Mercado Pago
MP_CLIENT_ID=...
MP_CLIENT_SECRET=...
MP_WEBHOOK_SECRET=...
MP_NOTIFICATION_URL=https://<tunnel>/api/v1/webhooks/mercadopago

# Alertas (opcional)
DISCORD_WEBHOOK_URL=https://discord.com/api/webhooks/...
```

Gere os segredos:

```bash
openssl rand -base64 48   # JWT_SECRET
openssl rand -base64 32   # CRED_KEY (32 bytes para AES-256)
```

## 3. Banco de dados (Supabase)

### Opção A — projeto na nuvem (recomendado para o piloto)

1. Crie um projeto em https://supabase.com/dashboard.
2. Em **Project Settings > Database**, copie a conexão **Session pooler** (porta `5432`).
3. Monte a `DB_URL` no formato JDBC:

```bash
export DB_URL="jdbc:postgresql://aws-0-<região>.pooler.supabase.com:5432/postgres?user=postgres.<project-ref>&password=<senha>&sslmode=require"
```

> Use o pooler em modo **session** (não transaction) para preservar `@Lock`/transações e o Flyway.

### Opção B — Supabase local (Docker)

```bash
supabase init
supabase start
supabase status
```

Copie a `DB URL` exibida e converta para JDBC:

```bash
export DB_URL="jdbc:postgresql://127.0.0.1:54322/postgres?user=postgres&password=postgres"
export DB_USER=postgres
export DB_PASSWORD=postgres
```

Verifique a conexão:

```bash
psql "postgresql://postgres:<senha>@<host>:5432/postgres?sslmode=require" -c "select version();"
```

## 4. Migrations Flyway

O backend aplica as migrations no startup (`spring.flyway.enabled=true`). Para rodar manualmente:

```bash
cd backend
./mvnw flyway:migrate \
  -Dflyway.url="$DB_URL" \
  -Dflyway.user="$DB_USER" \
  -Dflyway.password="$DB_PASSWORD"
```

Confira as tabelas e views:

```bash
psql "postgresql://<user>:<password>@<host>:5432/postgres?sslmode=require" -c "\dt"
psql "postgresql://<user>:<password>@<host>:5432/postgres?sslmode=require" -c "\dv"
```

Esperado:

- Tabelas: `organizations`, `events`, `ticket_lots`, `orders`, `tickets`, `webhook_logs`, `door_sale_entries`, `checkin_attempts`, `users`, `platform_settings`.
- Views: `v_ticket_lot_status`, `v_lot_sales`, `v_event_dashboard`.

> Se o Flyway acusar checksum divergente em desenvolvimento, rode `./mvnw flyway:repair ...` ou recrie o banco local.

## 5. Seed do Concierge (Favo Sonoro)

O profile `dev` inclui o seed `R__favo_sonoro_dev.sql`. Para aplicar manualmente:

```bash
psql "postgresql://<user>:<password>@<host>:5432/postgres?sslmode=require" \
  -f backend/src/main/resources/db/seed/R__favo_sonoro_dev.sql
```

Crie os usuários (organizador e 2 operadores) e vincule as credenciais de split:

```bash
bash infra/scripts/seed-concierge.sh
```

O script imprime os e-mails/senhas iniciais (troque em produção).

## 6. Backend (Java 21 + Spring Boot 3)

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Health check:

```bash
curl -s http://localhost:8080/actuator/health
# {"status":"UP"}
```

Testes (inclui Testcontainers; requer Docker):

```bash
./mvnw verify
```

## 7. Frontend (Astro + Tailwind + React)

```bash
cd frontend
npm install
npm run dev
```

Acesse:

- Página do evento: http://localhost:4321/e/favo-sonoro
- Portaria: http://localhost:4321/portaria
- Painel: http://localhost:4321/painel
- Login: http://localhost:4321/entrar

Build de produção:

```bash
npm run build
npm run preview
```

> A câmera exige **contexto seguro** (HTTPS) em celulares. `localhost` funciona no desktop; para testar no celular, use um túnel HTTPS (seção 8).

## 8. Túnel HTTPS para o webhook do Mercado Pago

O Mercado Pago precisa de uma URL pública HTTPS. Escolha uma opção.

### cloudflared

```bash
cloudflared tunnel --url http://localhost:8080
```

Copie a URL `https://<aleatório>.trycloudflare.com` e configure:

```bash
export MP_NOTIFICATION_URL="https://<aleatório>.trycloudflare.com/api/v1/webhooks/mercadopago"
```

### ngrok

```bash
ngrok http 8080
```

Copie a URL `https://<aleatório>.ngrok-free.app` e configure:

```bash
export MP_NOTIFICATION_URL="https://<aleatório>.ngrok-free.app/api/v1/webhooks/mercadopago"
```

Reinicie o backend após alterar `MP_NOTIFICATION_URL`.

Teste o túnel:

```bash
curl -i https://<tunnel>/actuator/health
```

Para testar a portaria no celular, exponha também o frontend:

```bash
cloudflared tunnel --url http://localhost:4321
# ou: ngrok http 4321
```

## 9. Mercado Pago Sandbox

1. Acesse https://www.mercadopago.com.br/developers/panel/app e crie uma aplicação **Marketplace**.
2. Copie `CLIENT_ID` e `CLIENT_SECRET` para `MP_CLIENT_ID`/`MP_CLIENT_SECRET`.
3. Em **Webhooks**, cadastre `https://<tunnel>/api/v1/webhooks/mercadopago`, evento `payment`, e copie o segredo para `MP_WEBHOOK_SECRET`.
4. Em **Test users**, crie um vendedor (organizador) e um comprador.
5. Faça o OAuth do vendedor (uma vez, no Concierge) e guarde o `access_token` criptografado (`CRED_KEY`).
6. Gere um pedido de teste e pague o Pix com o usuário comprador.

Validação rápida do webhook:

```bash
curl -i -X POST "https://<tunnel>/api/v1/webhooks/mercadopago" \
  -H "Content-Type: application/json" \
  -H "x-signature: ts=<ts>,v1=<hmac>" \
  -H "x-request-id: <uuid>" \
  -d '{"type":"payment","data":{"id":"<payment-id>"}}'
```

> Sem assinatura válida o backend responde `401 WEBHOOK_SIGNATURE_INVALID` e grava o log com `REJECTED_SIGNATURE`.

## 10. Brevo

1. Crie a conta em https://app.brevo.com.
2. Valide o domínio remetente (SPF, DKIM e DMARC).
3. Crie uma API key com permissão de e-mail transacional.
4. Preencha `BREVO_API_KEY`, `BREVO_FROM_EMAIL` e `BREVO_FROM_NAME`.

Teste o envio:

```bash
curl -s -X POST https://api.brevo.com/v3/smtp/email \
  -H "api-key: $BREVO_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "sender": {"email": "'"$BREVO_FROM_EMAIL"'", "name": "FastTique"},
    "to": [{"email": "seu@email.com"}],
    "subject": "Teste FastTique",
    "htmlContent": "<p>Ambiente local OK</p>"
  }'
```

## 11. Smoke test ponta a ponta

1. Abra `http://localhost:4321/e/favo-sonoro` e compre 1 ingresso no lote ativo.
2. Pague o Pix no Sandbox (conta compradora).
3. Verifique:
   - `webhook_logs` com `processing_status = PROCESSED`;
   - pedido `PAID` e `quantity` ingressos em `tickets`;
   - Magic Link `/ingresso/<accessToken>` exibindo o QR;
   - PDF em `/api/v1/public/orders/<accessToken>/pdf`;
   - e-mail recebido (Brevo).
4. Faça login no painel e confira faturamento, vendas por lote, cortesias e check-ins.
5. Abra a portaria em 2 celulares (ou 2 abas) e leia o mesmo QR: a primeira deve liberar; a segunda deve exibir `ALREADY_USED` com horário/operador.
6. Teste a busca por nome/CPF e o contador `+1`/`-1` de venda na porta.
7. Simule offline (DevTools > Network > Offline), leia um QR do snapshot, reconecte e confira a sincronização.

## 12. Troubleshooting

| Sintoma | Causa provável | Correção |
|---|---|---|
| `401 WEBHOOK_SIGNATURE_INVALID` | Manifesto/segredo errado ou corpo reserializado | Use o corpo bruto; confira `x-request-id`, `ts` e `MP_WEBHOOK_SECRET` |
| Webhook não chega | URL não pública/HTTPS ou backend parado | Verifique o túnel e `MP_NOTIFICATION_URL`; reinicie o backend |
| CORS bloqueado | Origem fora de `CORS_ORIGINS` | Inclua `http://localhost:4321` e a URL do túnel |
| Flyway checksum mismatch | Migration editada após aplicada | `flyway repair` (dev) ou recrie o banco |
| `@Lock`/transação estranha | Pooler em modo transaction | Use o pooler **session** (`:5432`) |
| Câmera não abre no celular | Sem HTTPS | Use túnel HTTPS ou Netlify preview |
| E-mail não envia | Domínio não verificado/limite | Confira SPF/DKIM/DMARC e o painel do Brevo |
| Pix não confirma | Sandbox sem pagamento real | Pague com a conta compradora de teste |

## 13. Encerrar o ambiente

```bash
# backend/frontend: Ctrl+C
supabase stop            # se usou Supabase local
docker compose -f infra/docker-compose.yml down
```

## 14. Próximos passos

- Executar o checklist R1 de `research.md` antes de implementar o adaptador Mercado Pago.
- Preencher `docs/sandbox-checklist.md` com as evidências.
- Rodar `/speckit-tasks` para gerar as tarefas de implementação.
