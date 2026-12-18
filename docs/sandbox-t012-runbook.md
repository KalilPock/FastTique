# T012 — Pacote de validação do Sandbox Mercado Pago (R1)

Roteiro operacional para validar OAuth, split Pix com `application_fee`, webhook
assinado, reconsulta, idempotência e estorno **antes** de produção com dinheiro
real. A execução é manual e depende de contas reais no Mercado Pago Sandbox.

Referências: [`docs/sandbox-checklist.md`](sandbox-checklist.md) e
[`specs/001-mvp-fasttique-pix/research.md`](../specs/001-mvp-fasttique-pix/research.md).

> Execução pausada em 2026-12-18: veja o handoff em
> [`docs/sandbox-t012-progress.md`](sandbox-t012-progress.md).

## 0. Pré-requisitos

- Conta de teste **vendedor/organizador** no Mercado Pago (CPF/MEI + dados de recebimento).
- Conta de teste **comprador** no Mercado Pago.
- Conta bancária externa (Nubank, Inter, Itaú, BB, ...) para pagar o Pix fora do saldo MP.
- Aplicação **Marketplace** criada em Developers > Suas integrações, com `client_id`/`client_secret`.
- `MP_WEBHOOK_SECRET` copiado do painel de Webhooks da aplicação.
- `cloudflared` ou `ngrok` instalado para expor o backend local via HTTPS.

## 1. Configurar `infra/.env`

Para o Sandbox local usamos `PAYMENT_MODE=mercadopago` com `DEPLOYMENT_ENV=local`
(isso desativa o validador de produção, mas mantém o gateway real). Se ainda não
existir, crie a partir do exemplo:

```bash
test -f infra/.env || cp infra/.env.example infra/.env
```

Preencha:

```dotenv
DEPLOYMENT_ENV=local
PAYMENT_MODE=mercadopago
MP_CLIENT_ID=<client_id da aplicação Marketplace>
MP_CLIENT_SECRET=<client_secret>
MP_WEBHOOK_SECRET=<segredo do webhook>
FRONTEND_URL=http://localhost:4321
CORS_ORIGINS=http://localhost:4321
```

`MP_NOTIFICATION_URL` e `MP_OAUTH_REDIRECT_URI` são preenchidos pelo script de túnel.

## 2. Subir o stack e abrir o túnel

```bash
cd infra
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --wait postgres backend
cd ..
bash infra/scripts/sandbox-tunnel.sh
```

O script imprime e grava em `infra/.env`:

- `MP_NOTIFICATION_URL=https://<tunel>/api/v1/webhooks/mercadopago`
- `MP_OAUTH_REDIRECT_URI=https://<tunel>/api/v1/payment/oauth/callback`

e recria o backend para carregar as URLs. **Importante:** cada reinício do túnel
muda a URL do `cloudflared`; atualize também a URL de webhook no painel do
Mercado Pago se necessário.

Confira a saúde: `curl -s http://localhost:8081/actuator/health`.

## 3. Conectar a conta do organizador (OAuth)

Faça login como organizador e obtenha a URL de autorização:

```bash
TOKEN=$(curl -s -X POST http://localhost:8081/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"organizador@favo-sonoro.test","password":"FastTique!2026"}' \
  | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')

curl -s http://localhost:8081/api/v1/organizer/payment/mercadopago/oauth/start \
  -H "Authorization: Bearer ${TOKEN}"
```

Abra `authorizationUrl` em uma janela anônima logada na conta **vendedor** de
teste. Ao autorizar, o callback deve redirecionar para
`http://localhost:4321/painel?mercadopago=connected`.

Valide a credencial persistida:

```bash
docker compose -f infra/docker-compose.yml exec -T postgres psql \
  -U fasttique -d fasttique -c \
  "select name, gateway_onboarded_at, gateway_credentials_enc is not null as has_credentials from organizations;"
```

Esperado: `gateway_onboarded_at` preenchido e `has_credentials = t`.

## 4. Criar o pedido e gerar o Pix

Pela interface (`http://localhost:4321/e/favo-sonoro`) ou via API:

```bash
KEY=$(cat /proc/sys/kernel/random/uuid)
curl -s -X POST http://localhost:8081/api/v1/public/events/favo-sonoro/orders \
  -H 'Content-Type: application/json' -H "Idempotency-Key: ${KEY}" \
  -d '{"quantity":1,"buyer":{"name":"Sandbox T012","email":"sandbox@example.com","cpf":"11144477735"}}' \
  | python3 -m json.tool
```

Guarde `accessToken`, `pix.copyPaste` e `orderId`. Esperado: `PENDING_PAYMENT`,
`pix.copyPaste` presente e `expiresAt` coerente (P0.2: sem `date_of_expiration`
quando o hold é curto).

## 5. Pagar de uma conta bancária externa

1. Pague o `pix.copyPaste` usando o app do banco externo (não use saldo MP).
2. Acompanhe o status público:

```bash
TOKEN=<accessToken>
curl -s "http://localhost:8081/api/v1/public/orders/${TOKEN}" | python3 -m json.tool
```

Esperado: `PAID` com `tickets[]` e `pdfUrl`. Se o webhook atrasar, aguarde a
reconciliação (`RECONCILIATION_INTERVAL_MS`, padrão 120 s).

## 6. Evidência e conferência de valores

```bash
bash infra/scripts/sandbox-order-report.sh "${TOKEN}"
```

Confira:

- `status = PAID`, `tickets = quantity`, `tickets_valid = quantity`.
- `webhook_logs >= 1` com `webhook_statuses` contendo `PROCESSED` (sem `REJECTED_SIGNATURE`).
- `gateway_fee_cents` não nulo e `organizer_net_cents = total_charged_cents - platform_fee_cents - gateway_fee_cents`.
- `email_status` caminha para `SENT` (ou `FAILED` com motivo, sem bloquear o Magic Link).

## 7. Idempotência (reenviar o webhook 3×)

Carregue o segredo e o `payment_id` e reenvie o mesmo `payment.updated` três
vezes com assinatura válida:

```bash
set -a; source infra/.env; set +a
PAYMENT_ID=$(bash infra/scripts/sandbox-order-report.sh <orderId> \
  | python3 -c 'import sys,json; print(json.load(sys.stdin)["gateway_payment_id"])')

for i in 1 2 3; do
  TS=$(date +%s)
  RID=$(cat /proc/sys/kernel/random/uuid)
  MANIFEST="id:${PAYMENT_ID};request-id:${RID};ts:${TS};"
  SIG=$(printf '%s' "${MANIFEST}" | openssl dgst -sha256 -hmac "${MP_WEBHOOK_SECRET}" | awk '{print $NF}')
  curl -s -o /dev/null -w "replay ${i}: %{http_code}\n" \
    -X POST "http://localhost:8081/api/v1/webhooks/mercadopago?data.id=${PAYMENT_ID}&type=payment" \
    -H 'Content-Type: application/json' \
    -H "X-Signature: ts=${TS},v1=${SIG}" \
    -H "X-Request-Id: ${RID}" \
    -d "{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"${PAYMENT_ID}\"}}"
done
```

Esperado: apenas 1 transição para `PAID`, N ingressos únicos, 1 e-mail e **3
linhas** em `webhook_logs` (a primeira `PROCESSED`, as demais `DUPLICATE`).
Confira novamente com `sandbox-order-report.sh`.

> O script `infra/scripts/test-webhook-and-concurrency.sh` cobre o mesmo webhook
> e também dispara 15 reservas concorrentes (cria até 2 Pix adicionais no
> Sandbox). Use-o à parte se quiser revalidar a atomicidade de estoque.

## 8. Estorno

1. Estorne o pagamento no painel do Mercado Pago.
2. Aguarde o webhook de `refunded`/`charged_back`.
3. Rode o relatório novamente.

Esperado: pedido `REFUNDED`, ingressos `VALID` → `CANCELLED` e alerta
`MANUAL_REVIEW` se algum ingresso já estiver `CHECKED_IN`.

## 9. Registrar a evidência

Preencha a seção **4. Evidence log** de `docs/sandbox-checklist.md` e marque os
itens da seção 2/3. Cole a saída sanitizada de `sandbox-order-report.sh`.
T012 só fecha quando todos os itens estiverem verdes.

## Troubleshooting

| Sintoma | Causa provável | Ação |
|---|---|---|
| `WEBHOOK_SIGNATURE_INVALID` | `MP_WEBHOOK_SECRET` errado ou URL antiga no painel | Recopie o segredo e reveja a URL do túnel |
| `GATEWAY_UNAVAILABLE` no checkout | Organizador sem OAuth ou env incompleto | Repita a seção 3 e confira `MP_CLIENT_ID/SECRET` |
| OAuth retorna `?mercadopago=error` | `state` expirado/inválido ou redirect URI divergente | Reinicie o fluxo e confira `MP_OAUTH_REDIRECT_URI` |
| Pagamento aprovado, pedido pendente | Webhook perdido | Verifique `webhook_logs` e aguarde a reconciliação |
| Túnel cai ao fechar o terminal | Processo filho encerrado | Rode novamente `sandbox-tunnel.sh` |
| `SSL_ERROR_SYSCALL` / `EOF` ao criar quick tunnel | Rede bloqueia `api.trycloudflare.com:443` | Use `ngrok` (`TUNNEL_PROVIDER=ngrok`) ou uma URL pública/staging |
| D+0 não confirmado | Liquidação do Sandbox | Documente D+1 e valide com o produtor (Plan B/Efí se inviável) |

Se qualquer item crítico falhar, **não** habilite Mercado Pago como gateway
principal; execute o checklist equivalente da Efí (R1-B) e troque apenas o
adaptador `PaymentGatewayPort`.
