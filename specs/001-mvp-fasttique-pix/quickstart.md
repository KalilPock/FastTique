# Quickstart & Ambiente Local: FastTique MVP

**Feature**: `001-mvp-fasttique-pix`
**Target Pilot**: Festival Favo Sonoro (Paranaguá)

---

## 1. Pré-requisitos

- **Java 21+** e **Maven** (ou `./mvnw`)
- **Node.js 20+** e **npm/pnpm** (para o front-end Astro + Tailwind PWA)
- Projeto criado no **Supabase** (PostgreSQL 15+)
- Conta de desenvolvedor no **Mercado Pago** (credenciais de Teste/Produção + conta secundária para simular o organizador)
- Conta gratuita na **Brevo** com chave de API SMTP/Transacional ativa
- **Cloudflared** ou **ngrok** instalado para expor o webhook HTTPS localmente

---

## 2. Configuração de Variáveis de Ambiente

Crie o arquivo `.env` na raiz do backend (nunca versione este arquivo no Git):

```env
# Banco de Dados (Supabase - Connection Pooler ou Direct)
DB_URL=jdbc:postgresql://[aws-0-sa-east-1.pooler.supabase.com:5432/postgres](https://aws-0-sa-east-1.pooler.supabase.com:5432/postgres)
DB_USERNAME=postgres.seu_projeto
DB_PASSWORD=sua_senha_supabase

# Segurança & Autenticação
JWT_SECRET=gere_uma_chave_aleatoria_segura_de_64_caracteres
TICKET_HMAC_SECRET=outra_chave_secreta_para_assinatura_de_tokens

# Mercado Pago (Marketplace / Split)
MP_APP_ID=seu_app_id
MP_CLIENT_SECRET=seu_client_secret
MP_PLATFORM_ACCESS_TOKEN=seu_access_token_plataforma
MP_WEBHOOK_SECRET=sua_assinatura_secreta_webhook
MP_OAUTH_REDIRECT_URI=[https://sua-url-tunel.trycloudflare.com/api/v1/webhooks/mercadopago/oauth](https://sua-url-tunel.trycloudflare.com/api/v1/webhooks/mercadopago/oauth)

# E-mail Transacional (Brevo)
BREVO_API_KEY=xkeysib-sua_chave_brevo
MAIL_FROM_EMAIL=ingressos@fasttique.com.br
MAIL_FROM_NAME=FastTique Ingressos

# URLs da Aplicação
APP_PUBLIC_URL=http://localhost:4321
API_PUBLIC_URL=[https://sua-url-tunel.trycloudflare.com](https://sua-url-tunel.trycloudflare.com)