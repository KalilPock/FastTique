# Runbook de Deploy — Backend OCI + Frontend Netlify

Checklist operacional para publicar o FastTique em produção depois da validação
T012 (`docs/sandbox-t012-runbook.md`). O backend roda em Docker Compose + Caddy
na VM OCI ARM64; o frontend é estático e publicado na Netlify.

> Nunca faça deploy com dinheiro real antes de `docs/sandbox-checklist.md` 100%
> verde. O backend valida a configuração de produção no boot e falha fechado
> (`ProductionConfigurationValidator`).

## 1. Pré-requisitos no host OCI

O provisionamento detalhado (VCN, Security List, VM ARM64, firewall, Docker,
DNS, backups e hardening) está em
[`docs/oci-provisioning.md`](oci-provisioning.md). Resumo:

- VM OCI Always Free ARM64 com Docker + Compose v2, portas **80** e **443**
  liberadas no Security List / firewall.
- DNS `api.<domínio>` apontando para o IP público da VM (Caddy emite o TLS
  automaticamente via ACME).
- Acesso SSH configurado para o usuário de deploy, somente por chave.
- Diretório de deploy (ex.: `/opt/fasttique`) com o repositório clonado e
  `infra/.env` preenchido **apenas no host** (nunca commitar), com
  `chmod 600`.

## 2. `infra/.env` de produção

Parta de `infra/.env.example` e ajuste, no mínimo:

```dotenv
DEPLOYMENT_ENV=production
PAYMENT_MODE=mercadopago

POSTGRES_DB=fasttique
POSTGRES_USER=fasttique
POSTGRES_PASSWORD=<senha forte>
POSTGRES_PORT=5433

CADDY_SITE_ADDRESS=api.<domínio>
CADDY_HTTP_PORT=8088
ACME_EMAIL=<e-mail responsável pelo TLS>
BACKEND_PORT=8081

JWT_SECRET=<openssl rand -base64 48>   # >= 32 caracteres, sem placeholders
CRED_KEY=<openssl rand -base64 32>     # >= 32 caracteres, sem placeholders

MP_CLIENT_ID=<client id da aplicação Marketplace>
MP_CLIENT_SECRET=<client secret>
MP_WEBHOOK_SECRET=<segredo do webhook>
MP_NOTIFICATION_URL=https://api.<domínio>/api/v1/webhooks/mercadopago
MP_OAUTH_REDIRECT_URI=https://api.<domínio>/api/v1/payment/oauth/callback

BREVO_KEY=<chave Brevo>
BREVO_FROM_EMAIL=ingressos@<domínio>
BREVO_FROM_NAME=FastTique Ingressos

DISCORD_WEBHOOK=<webhook de alertas, opcional>
CORS_ORIGINS=https://<site>.netlify.app
FRONTEND_URL=https://<site>.netlify.app
```

Regras do validador de produção (`@Profile("prod")`):

- `PAYMENT_MODE` precisa ser exatamente `mercadopago`.
- `MP_CLIENT_ID`, `MP_CLIENT_SECRET` e `MP_WEBHOOK_SECRET` obrigatórios.
- `MP_NOTIFICATION_URL`, `MP_OAUTH_REDIRECT_URI`, `FRONTEND_URL` e todos os
  itens de `CORS_ORIGINS` devem ser **HTTPS públicos**, sem `localhost`,
  `127.0.0.1` ou `::1`.
- `JWT_SECRET` e `CRED_KEY` precisam ter ≥ 32 caracteres e não podem conter
  marcadores de exemplo (`change-me`, `dev-only`, `test-only`, `placeholder`).

Cadastre no painel do Mercado Pago as mesmas URLs públicas de webhook e
`redirect_uri` do OAuth usadas em `MP_NOTIFICATION_URL` e
`MP_OAUTH_REDIRECT_URI`.

Validação rápida no host (falha se faltar algo):

```bash
cd /opt/fasttique/infra
docker compose config --quiet
```

## 3. Deploy do backend

O workflow `.github/workflows/backend-deploy.yml` (hoje `workflow_dispatch`)
roda os testes, publica a imagem ARM64 no GHCR e executa
`bash infra/scripts/deploy.sh` via SSH. Configure em **Settings > Secrets and
variables > Actions** (environment `production`):

| Secret | Conteúdo |
|---|---|
| `OCI_HOST` | IP/hostname da VM |
| `OCI_USER` | usuário SSH |
| `OCI_SSH_KEY` | chave privada SSH |
| `OCI_DEPLOY_PATH` | caminho do repo na VM, ex.: `/opt/fasttique` |

Depois de provisionar a VM e testar o `workflow_dispatch`, descomente o
trigger de `push` no workflow quando o processo estiver estável.

Deploy manual/rollback no host:

```bash
cd /opt/fasttique
# deploy com a imagem já publicada
BACKEND_IMAGE=ghcr.io/<owner>/fasttique-backend:<tag> bash infra/scripts/deploy.sh

# rollback: use uma tag anterior do GHCR
BACKEND_IMAGE=ghcr.io/<owner>/fasttique-backend:<sha-anterior> bash infra/scripts/deploy.sh
```

`deploy.sh` faz `docker compose pull backend` (ou build local se
`BACKEND_IMAGE` não for informado), sobe a stack e aguarda o health check do
backend.

## 4. Deploy do frontend (Netlify)

- Build command: `npm run build` (diretório `frontend/`).
- Publish directory: `dist`.
- Variável de ambiente obrigatória no painel da Netlify (Production e Deploy
  previews): `PUBLIC_API_URL=https://api.<domínio>/api/v1`.

> `npm run build` **falha de propósito** se `PUBLIC_API_URL` não estiver
> definida fora do modo dev (`frontend/src/lib/api.ts`). O workflow de CI já
> define um valor local para o build de teste.

Arquivos `frontend/netlify.toml` e `frontend/public/_redirects` já fazem os
rewrites das rotas dinâmicas (`/e/*`, `/ingresso/*`, `/painel/*`,
`/portaria/*`) para os respectivos `index.html`.

## 5. Smoke checks pós-deploy

```bash
curl -fsS https://api.<domínio>/actuator/health
curl -fsS https://api.<domínio>/actuator/health/readiness
curl -fsS https://api.<domínio>/api/v1/public/events/favo-sonoro | head -c 200
curl -fsSI https://<site>.netlify.app/ | head -n 5
```

Checklist funcional mínimo:

- [ ] Abrir `/e/favo-sonoro` no celular e confirmar que a API aponta para
      `https://api.<domínio>/api/v1` (Network sem erros de CORS).
- [ ] Login do organizador em `/entrar` redireciona para `/painel`.
- [ ] OAuth do Mercado Pago conclui e grava credencial criptografada.
- [ ] Pix real de baixo valor aparece no checkout e o webhook chega
      (`/api/v1/webhooks/mercadopago`).
- [ ] Magic Link `/ingresso/<token>` abre, gera QR e PDF.
- [ ] PWA da portaria abre com HTTPS e o service worker registra.
- [ ] `docs/runbook-evento.md` revisado com a equipe antes da abertura.

## 6. Backup e retenção

```bash
# dump comprimido em infra/backups/ (mantém os 14 mais novos por padrão)
bash infra/scripts/backup-db.sh

# opcional: sobrescrever diretório/retenção
BACKUP_DIR=/var/backups/fasttique BACKUP_KEEP=30 bash infra/scripts/backup-db.sh
```

Agende o script em cron/systemd no host e replique os backups para fora da VM.
O volume `infra_postgres_data` guarda o banco; nunca use `dev-down.sh --wipe` em
produção.
