# FastTique

Plataforma de bilheteria digital **Pix-first** focada em microeventos e festivais independentes, projetada para oferecer checkout instantâneo sem atrito, split de pagamento nativo e operação de portaria resiliente.

> **Evento Piloto:** Festival Favo Sonoro (Paranaguá) — abertura de vendas prevista para janeiro.

## Proposta de Valor

- **Checkout Mobile-First Sem Conta:** Compra rápida via Pix em páginas estáticas otimizadas para 4G, sem exigir cadastro ou senha do comprador.
- **Split Pix Nativo (D+0):** Repasse automático direto na conta do organizador via API do gateway (Mercado Pago ou Efí), com taxa configurável da plataforma (5% no piloto, com motor dinâmico por evento/organizador).
- **Portaria Unificada (PWA):** Tela única no celular da equipe combinando leitor de QR Code pela câmera, lista de cortesias/artistas, busca por CPF/nome e contador de vendas na porta — com modelo *online-first* e fallback offline em quedas de 4G.
- **Entrega Imediata:** Acesso ao ingresso via Magic Link (`/ingresso/{accessToken}`), PDF gerado sob demanda enviado por e-mail transacional e compartilhamento manual via WhatsApp (`wa.me`).

## Arquitetura e Stack Tecnológica

- **Frontend:** Astro + Tailwind CSS + Ilhas React (TypeScript), hospedado na **Netlify**.
- **Backend:** Java 21 + Spring Boot 3 (Virtual Threads, Spring Security/JWT, Spring Data JPA, OpenPDF + ZXing), rodando em containers Docker Compose com **Caddy** (HTTPS automático) na **Oracle Cloud Infrastructure (OCI Always Free ARM64)**.
- **Banco de Dados:** PostgreSQL gerenciado (**Neon** ou **Supabase**), em modelo Multi-tenant (*Shared Database, Shared Schema*) isolado por `organization_id` e `event_id`.
- **Integrações:** Gateway Pix via Strategy Pattern (`PaymentGatewayPort`) e e-mail transacional via Resend/Brevo.

## Escopo do MVP

**Incluído no MVP:**
- Página pública do evento (`/e/favo-sonoro`) e checkout Pix com polling de confirmação.
- Split Pix automático (5% plataforma + tarifa percentual do gateway) com snapshot imutável no pedido.
- Setup concierge (via seed/admin interno) para organização, lotes e credenciais de split.
- Magic Link, PDF com QR Code opaco (`UUIDv4`/`SecureRandom`) e envio por e-mail.
- PWA de portaria com check-in atômico (`VALID -> CHECKED_IN`) e fallback offline com fila de sincronização.

**Explicitamente fora do MVP:**
- Mapa de assentos numerados.
- Revenda ou transferência de ingressos entre usuários.
- Emissão automática de Nota Fiscal (NF-e).
- Pagamento por cartão de crédito ou boleto.
- Aplicativos nativos em lojas e portal self-service de cadastro para organizadores.

## Governança e Qualidade

As regras arquiteturais, restrições de escopo e gates obrigatórios (testes de split em centavos, idempotência de webhook, concorrência no último ingresso, `webhook_logs` imutável e validação em Sandbox) estão formalizados em [`.specify/memory/constitution.md`](.specify/memory/constitution.md).

## Status do Projeto

MVP implementado (Fases 1–7 concluídas) e hardening P1 aplicado (reconciliação de pagamentos, webhook limitado/redigido, idempotência de check-in, CORS/rotas dinâmicas). Backend: `./mvnw test` (98 testes verdes). Frontend: `npm run typecheck && npm run test && npm run build` (15 testes) e 8 E2E Playwright (checkout, ingresso, painel, portaria offline), verdes. Pendente: validação manual em Sandbox Mercado Pago (T012) antes de produção com dinheiro real.

### Desenvolvimento local (mock)

Em um comando (PostgreSQL + backend `mock` + seed + Astro dev):

```bash
bash infra/scripts/dev-up.sh
```

- Página pública: http://localhost:4321/e/favo-sonoro
- Login organizador: `organizador@favo-sonoro.test` / `FastTique!2026`
- Login portaria: `portaria@favo-sonoro.test` / `FastTique!2026`
- API: http://localhost:8081/actuator/health

Para aprovar um Pix do checkout mock e ver os ingressos:

```bash
TOKEN=$(docker exec infra-postgres-1 psql -U fasttique -d fasttique -tAc \
  "select access_token from orders where status='PENDING_PAYMENT' order by created_at desc limit 1")
curl -X POST "http://localhost:8081/api/v1/public/dev/orders/$TOKEN/pay"
```

Encerrar: `bash infra/scripts/dev-down.sh` (ou `--wipe` para apagar o volume).

### Validação Sandbox Mercado Pago (T012)

Roteiro completo em [`docs/sandbox-t012-runbook.md`](docs/sandbox-t012-runbook.md).
Apoio: `bash infra/scripts/sandbox-tunnel.sh` (túnel HTTPS + URLs no `.env`) e
`bash infra/scripts/sandbox-order-report.sh <orderId|accessToken>` (evidência).
O checklist de aceite fica em [`docs/sandbox-checklist.md`](docs/sandbox-checklist.md).

### Comandos rápidos
- Testes backend: `cd backend && ./mvnw test`
- Testes frontend: `cd frontend && npm run test`
- E2E (Playwright): `cd frontend && npx playwright test`
- Carga (k6): `bash load/run-local.sh` (ver [`load/README.md`](load/README.md))
- Build frontend: `cd frontend && npm run build`
- Deploy: [`docs/deploy-runbook.md`](docs/deploy-runbook.md) — `bash infra/scripts/deploy.sh` (OCI) + Netlify (frontend)
- Provisionamento OCI: [`docs/oci-provisioning.md`](docs/oci-provisioning.md)
- Revisão de segurança/qualidade: [`docs/security-review.md`](docs/security-review.md)
