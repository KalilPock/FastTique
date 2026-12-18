# Revisão de Segurança e Qualidade — FastTique MVP

**Data**: 2026-12-18
**Escopo**: backend Spring Boot, frontend Astro/PWA, infraestrutura Docker/Caddy/Netlify,
scripts operacionais e CI.
**Contexto**: revisão pré-produção, antes do T012 (Sandbox Mercado Pago) e do
primeiro deploy OCI.

## 1. Controles verificados (OK)

| Área | Evidência |
|---|---|
| Senhas | BCrypt (`BCryptPasswordEncoder`); login sem mensagem que diferencia e-mail inexistente de senha errada |
| JWT | HS256, issuer validado, expiração 12 h, segredo obrigatório por env; token em `sessionStorage` (não persiste em `localStorage`) |
| Autorização | Rotas públicas explícitas; `/organizer/**` exige `ORGANIZER`/`PLATFORM_ADMIN`; `/checkin/**` exige `DOOR_OPERATOR`/`ORGANIZER`/`PLATFORM_ADMIN` |
| Multi-tenant | `TenantGuard` + testes de isolamento (`TenantIsolationIT`) |
| Webhook | Limite de 64 KB lido em stream, HMAC-SHA256 em tempo constante, `X-Idempotency-Key`, logs redigidos e append-only |
| Tokens | Magic Link/order token com 32 bytes `SecureRandom`; QR com UUIDv4; credenciais OAuth em AES-256-GCM com nonce aleatório |
| SQL | Queries parametrizadas (`?`/`:param`), sem concatenação de input |
| PII | E-mails/CPF mascarados nas respostas públicas/painel; relatório de evidência T012 agora omite e-mail do comprador |
| CORS | Allowlist por env, sem credenciais, métodos/headers explícitos |
| Rate limit | Login 10/min, pedidos 10/min, status 90/min, webhook 120/min por IP |
| Proxy | Caddy ignora `X-Forwarded-*` enviados pelo cliente por padrão; `trusted_proxies` não foi habilitado |
| Segredos em produção | `ProductionConfigurationValidator` falha fechado para modo de pagamento, credenciais MP, URLs HTTPS, CORS, `JWT_SECRET`, `CRED_KEY` e agora `BREVO_KEY` |
| Containers | Backend roda como usuário não-root; PostgreSQL publicado só em `127.0.0.1` e com senha obrigatória; `.env` fora do git |
| Dependências | `npm audit --omit=dev`: sem vulnerabilidades conhecidas no momento da revisão |

## 2. Correções aplicadas nesta revisão

- **Headers de segurança** no Caddy (`Strict-Transport-Security`,
  `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`,
  `Permissions-Policy`, remoção de `Server`) e na Netlify (`frontend/netlify.toml`).
  Configuração Caddy validada com `caddy validate`.
- **Fail-closed de e-mail**: `BREVO_KEY` agora é obrigatória em produção; sem ela
  o backend não sobe com profile `prod`.
- **Dependabot** (`.github/dependabot.yml`) para npm, Maven, GitHub Actions e
  imagem Docker do backend, com agrupamento de minor/patch.
- **CI do frontend** com `PUBLIC_API_URL` definido no job de build.
- **Relatório T012 sanitizado** (sem e-mail do comprador) e **túnel** com falha
  rápida e mensagem de erro clara.
- **Documentação** de deploy e provisionamento OCI (`docs/deploy-runbook.md`,
  `docs/oci-provisioning.md`), incluindo `chmod 600` no `.env`, firewall,
  rotação de logs Docker e criptografia de backup.

## 3. Riscos abertos e recomendações (não bloqueiam o piloto)

| # | Severidade | Achado | Recomendação |
|---|---|---|---|
| 1 | Média | Sem `Content-Security-Policy` no frontend; um XSS poderia ler o JWT do `sessionStorage` | Definir CSP por ambiente na Netlify após fixar o domínio da API (`connect-src 'self' https://api.<domínio>`, `frame-ancestors 'none'`, `base-uri 'self'`). Não há uso de `innerHTML`/`dangerouslySetInnerHTML` no código atual |
| 2 | Média | Backups são `.sql.gz` sem criptografia por padrão | Criptografar antes de sair do host (`age`/`gpg`) e replicar para storage externo; testar restore periodicamente. Já documentado no runbook OCI |
| 3 | Média | `BREVO_KEY` presente mas inválida só aparece como `email_status=FAILED` após uma compra | Monitorar alertas de e-mail falho no painel/Discord e validar a chave no primeiro smoke test de produção |
| 4 | Baixa/Média | Rate limiter em memória por instância; buckets nunca são removidos | Para o MVP (1 instância) é aceitável. Se escalar horizontalmente ou sofrer tráfego distribuído, mover para Redis e adicionar expiração/limite de buckets |
| 5 | Baixa | Ausência de MFA, lockout de conta e revogação de JWT (12 h) | Aceito no MVP. Avaliar MFA para `PLATFORM_ADMIN` e lista de revogação/refresh antes de ampliar o time |
| 6 | Baixa | Sem SAST/DAST nem scanner de CVE no CI (apenas Dependabot agora) | Adicionar CodeQL para Java/TypeScript e OWASP Dependency-Check ou `mvn org.owasp` no workflow |
| 7 | Baixa | Imagens `postgres:16-alpine`/`caddy:2-alpine`/`maven`/`eclipse-temurin` referenciadas por tag, não por digest | Fixar digest em produção ou usar Renovate/Dependabot para atualizar tags rapidamente |
| 8 | Baixa | Caddy sem access log por padrão | Habilitar `log` no Caddyfile com rotação/limite, se necessário para auditoria/forense |
| 9 | Baixa | `MP_OAUTH_AUTHORIZATION_URL` não é validada como HTTPS no validador | Adicionar `requireHttps` para esse campo se virar configurável por ambiente |
| 10 | Informativo | `application.yml` mantém defaults de desenvolvimento (`mock`, `dev-only-credential-key-change-me`) | Protegido pelo validador em `prod`; nunca iniciar produção sem `SPRING_PROFILES_ACTIVE=prod` e `DEPLOYMENT_ENV=production` |

## 4. Gates executados

- Backend: `./mvnw verify` (98 testes; 53 de integração com PostgreSQL 16 via
  Testcontainers) — verde.
- Frontend: `npm run typecheck`, `npm run test` (15 testes), `npm run build` —
  verdes.
- E2E: `npx playwright test` (8 testes) — verdes.
- Infra: `docker compose config --quiet`, `caddy validate`, `bash -n` em todos
  os scripts de `infra/scripts`, backup e `sandbox-order-report.sh` ensaiados.
