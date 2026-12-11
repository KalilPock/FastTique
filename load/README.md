# Teste de carga (k6)

Scripts para medir o caminho crítico de vendas (`GET evento` + `POST pedido`) sob
concorrência. Servem para validar o servidor/staging antes de abrir vendas reais.

## Pré-requisitos

- Stack local no ar (`bash infra/scripts/dev-up.sh`) ou uma URL de staging.
- [k6](https://grafana.com/docs/k6/latest/set-up/install-k6/) instalado
  (`sudo dnf install k6` no Fedora/Nobara).

## Início rápido (local)

```bash
bash load/run-local.sh
```

O script:

1. cria um evento descartável `load-<epoch>` com 100.000 ingressos;
2. roda `load/checkout.js` por ~1m40s (rampa 1→10 VUs, hold de 1m);
3. aplica os thresholds `checks > 99%`, `http_req_failed < 1%` e `p95 < 800 ms`.

Cada execução cria um evento novo, então não é preciso limpar estoque. Para
descartar tudo: `bash infra/scripts/dev-down.sh --wipe`.

## Ajustes

```bash
TARGET_VUS=30 HOLD=3m bash load/run-local.sh
QUANTITY=2 SLEEP=0.2 bash load/run-local.sh
BASE_URL=https://api.staging.fasttique.test/api/v1 \
  EVENT_SLUG=carga-2026 bash load/run-local.sh
```

| Variável | Default | Efeito |
|---|---|---|
| `TARGET_VUS` | `10` | VUs simultâneos |
| `RAMP_UP` / `HOLD` / `RAMP_DOWN` | `30s` / `1m` / `10s` | Duração das etapas |
| `QUANTITY` | `1` | Ingressos por pedido (1–6) |
| `SLEEP` | `0.5` | Pausa entre iterações (s) |
| `BASE_URL` | `http://localhost:8081/api/v1` | API alvo |
| `EVENT_SLUG` | `load-<epoch>` | Evento usado no teste |

## Limite de requisições (importante)

O backend limita `POST .../orders` a **10/min por IP**. Contra a porta local
(`:8081`), `load/lib.js` envia um `X-Forwarded-For` único por iteração para
tirar o rate limit do caminho e medir a capacidade real do backend.

Atrás do Caddy/staging o header é reescrito e o limite volta a valer por IP
real. Para testar throughput nesse cenário:

- rode o teste a partir de vários IPs de origem; ou
- libere temporariamente o limite em um ambiente de carga dedicado;
- nunca aponte o teste para produção com o bypass de `X-Forwarded-For` — o
  filtro confia no header apenas porque a porta é local.

## Dados e efeitos colaterais

- Cada iteração cria um pedido `PENDING_PAYMENT` (reserva de estoque por
  `hold_seconds`).
- E-mails usam `@fasttique.test`; sem chave Brevo o envio falha e não bloqueia a
  venda. Em staging com Brevo configurado, prefira um ambiente isolado.
- Pagamentos não são confirmados: o foco é a reserva/checkout, não o webhook.

## O que ainda não está coberto

O caminho de escrita da portaria (`POST /checkin/...`) precisa de um pool de
ingressos pagos; a atomicidade já é coberta por `CheckInAtomicityIT`,
`OfflineSyncIT` e pelo E2E `portaria-offline.spec.ts`. Um teste k6 de check-in
pode ser adicionado quando houver staging com pagamento automatizado.
