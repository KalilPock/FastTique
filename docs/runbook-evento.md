# Runbook do Evento — Festival Favo Sonoro

**Feature**: `001-mvp-fasttique-pix`
**Scope**: operação da noite do evento (portaria, contingência financeira, suporte).
**Público**: produtor, organização e equipe de portaria.

> Este runbook cobre as telas do painel (`/painel`) e os endpoints de contingência da US3
> (`contracts/api-contracts.md` §6). Ele deve ser lido antes da abertura dos portões.

## 1. Antes da abertura dos portões

- [ ] Confirmar `/actuator/health` e `/actuator/health/readiness` em `UP`.
- [ ] Verificar UptimeRobot e o canal de alertas no Discord (erros 500, health DOWN).
- [ ] Abrir `/painel` em um notebook/celular do produtor e confirmar que o evento correto
      está selecionado no topo.
- [ ] Conferir no painel: faturamento bruto/líquido, lotes ativos, cortesias emitidas,
      check-ins, vendas na porta e `totalEntries`.
- [ ] Abrir a PWA da portaria nos 2 celulares e confirmar snapshot atualizado.
- [ ] Testar a leitura de um QR de teste em cada dispositivo.
- [ ] Confirmar contador de vendas na porta em zero.
- [ ] Conferir bateria, rede 4G e plano de dados dos dispositivos.

## 2. Painel do organizador

Acesso em `/painel` com usuário `ORGANIZER` ou `PLATFORM_ADMIN`. A tela atualiza sozinha a
cada 3 s usando `ETag`/`If-None-Match` (respostas `304` não recarregam os números).

### 2.1 Leitura dos indicadores

| Indicador | Significado |
|---|---|
| Bruto (`grossCents`) | Total cobrado dos compradores em pedidos `PAID` |
| Taxa da plataforma | Snapshot de 5% gravado no pedido |
| Tarifa do gateway | Tarifa do Pix gravada no pedido |
| Líquido (`organizerNetCents`) | Bruto − taxa da plataforma − tarifa do gateway |
| Lotes | Vendidos, disponíveis, reservas pendentes e status (`ACTIVE`, `SOLD_OUT`, `UPCOMING`) |
| Cortesias emitidas | Ingressos gratuitos (`COURTESY/ARTIST/STAFF/VIP/MANUAL`) |
| Check-ins | Total, pagos e cortesias já utilizados |
| Vendas na porta | Contador `+1/-1` da portaria |
| Total de entradas | `check-ins + vendas na porta` — confira com as pulseiras entregues |
| Alertas | Conflitos abertos, pagamentos tardios e e-mails com falha |

Se o painel mostrar “dados podem estar desatualizados”, verifique a conexão e recarregue a
página; os números exibidos são a última leitura bem-sucedida.

## 3. Contingência financeira (aba Pedidos)

Filtros disponíveis: status (`PAID`, `PAID_LATE`, `EXPIRED`, `CANCELLED`, `REFUNDED`,
`PENDING_PAYMENT`), status do e-mail (`NOT_SENT`, `SENT`, `FAILED`) e busca por nome, e-mail
ou CPF. CPF e e-mail aparecem mascarados no painel.

### 3.1 Reenvio de e-mail

1. Abrir **Pedidos**, localizar o pedido (filtro `PAID` + busca por nome/CPF).
2. Tocar em **Reenviar e-mail**.
3. Se o comprador digitou o e-mail errado, informar um **e-mail alternativo** antes de
   **Confirmar reenvio** (o override fica registrado no envio).
4. O envio é assíncrono: o retorno imediato é `NOT_SENT`; o status final (`SENT`/`FAILED`)
   aparece na lista. O Magic Link continua disponível na tela do comprador.

### 3.2 Pagamento tardio (`PAID_LATE`)

Pedidos pagos depois da expiração não emitem ingressos automaticamente.

1. Filtrar por `PAID_LATE`.
2. Escolher uma ação:
   - **Emitir ingressos** (`ISSUE`): se o lote original ainda tiver saldo ≥ quantidade,
     baixa o estoque, muda o pedido para `PAID`, emite os ingressos e agenda o e-mail.
   - **Marcar estornado** (`MARK_REFUNDED`): muda o pedido para `REFUNDED`. O estorno
     financeiro é feito manualmente no painel do Mercado Pago (o MVP não chama a API de
     estorno).
3. Se aparecer `STOCK_UNAVAILABLE`, o lote não tem saldo. Decida com o produtor: abrir
   novo lote, negociar com o comprador ou marcar como estornado. Não force a emissão.

### 3.3 Estorno / cancelamento de pedido

1. Realizar o estorno no painel do Mercado Pago.
2. O webhook `refunded|charged_back` muda o pedido para `REFUNDED` e cancela ingressos
   `VALID`. Se algum ingresso já estiver `CHECKED_IN`, o sistema mantém o histórico e abre
   alerta para revisão.
3. Se o webhook não chegar, confirmar manualmente o estorno no gateway e usar
   **Marcar estornado** apenas em pedidos `PAID_LATE`; para pedidos `PAID`, acionar o
   responsável técnico para reprocessar o webhook.

## 4. Cortesias, Lista VIP e emissão manual (aba Cortesias)

1. Escolher a **Categoria**: `COURTESY`, `ARTIST`, `STAFF`, `VIP` ou `MANUAL`.
2. Escolher o **Modo de emissão**:
   - `QR + Magic Link`: gera QR e link pessoal `/ingresso/{accessToken}`; pode enviar e-mail.
   - `Somente lista`: entra apenas na lista da portaria (busca por nome/CPF), sem e-mail.
3. Preencher até **50 titulares** por chamada (nome obrigatório; CPF e e-mail opcionais).
4. `MANUAL` (emissão de contingência) exige uma **Observação**.
5. Manter **Enviar e-mail** marcado apenas quando o titular tiver e-mail e o modo for `QR`.
6. Tocar em **Emitir ingressos** e conferir a lista “Cortesias emitidas”. Para `QR`, o
   **Magic Link** pode ser copiado e enviado manualmente por WhatsApp.

Erros comuns: `INVALID_CPF` (CPF inválido), `VALIDATION_ERROR` (nome curto, mais de 50
titulares ou `MANUAL` sem observação), `RATE_LIMITED` (aguarde um minuto).

### 4.1 Cancelar ou reenviar um ingresso

- Cancelamento: disponível para ingressos `VALID`. Ingresso `CHECKED_IN` retorna
  `INVALID_STATE` (409) e não pode ser cancelado.
- Reenvio: disponível para ingressos `QR` com e-mail cadastrado; aceita e-mail alternativo.
  Ingressos `LIST_ONLY` não têm e-mail/QR para reenvio.

## 5. Alertas de portaria (aba Alertas)

1. Abrir **Alertas** e manter o filtro **Abertos** durante o evento.
2. Cada alerta mostra o resultado (`CONFLICT_DUPLICATE`, `CONFLICT_UNKNOWN_TOKEN`,
   `CONFLICT_CANCELLED`), titular, operador/dispositivo, horário da leitura e a **primeira
   entrada** registrada.
3. Revisar o caso com a portaria antes de liberar alguém manualmente.
4. Tocar em **Confirmar alerta** após a decisão; o alerta sai da lista de abertos.
5. Use **Todos** para auditar alertas já confirmados.

## 6. Portaria e queda de rede

### Leitura de QR Code
1. Abrir `/portaria` e permitir o uso da câmera (HTTPS obrigatório).
2. Ler o QR do ingresso.
3. Resultado esperado: `ADMITTED` (verde + som de liberado).
4. `ALREADY_USED` exibe horário e operador da primeira leitura.
5. Em caso de falha de câmera, usar busca manual por CPF/nome.

### Queda de rede (offline)
1. O app valida localmente contra o snapshot e enfileira o check-in.
2. `SyncStatus` mostra online/offline, fila e último sync.
3. Ao reconectar, a fila é sincronizada em lote (até 200 itens por chamada).
4. Conflitos aparecem como `CONFLICT_*` no app e na aba **Alertas** do painel; a primeira
   leitura é preservada e nada é desfeito automaticamente.

### Ingresso comprado durante o apagão
Se o ingresso foi emitido depois do último snapshot, a validação offline pode retornar
“não encontrado”. Use a busca (se o snapshot já tiver o titular) ou peça para aguardar a
rede; ao reconectar, sincronize a fila e confirme na aba **Alertas**.

## 7. Escalonamento

| Severidade | Situação | Ação |
|---|---|---|
| P1 | Backend fora / health DOWN | Acionar responsável técnico; checar logs e `docker compose ps` |
| P1 | Webhook não confirma pagamentos | Verificar túnel/HTTPS, `webhook_logs`, reconsulta do pagamento |
| P1 | Painel indisponível | Usar consulta direta no banco (somente leitura) e registrar horário |
| P2 | E-mail não envia | Magic Link na tela + reenvio pelo painel |
| P2 | `STOCK_UNAVAILABLE` em `PAID_LATE` | Decisão do produtor: novo lote, acordo ou estorno |
| P2 | Conflito de check-in offline | Revisar `checkin-alerts` e decidir liberação manual |
| P3 | Dúvida de comprador | Consultar pedido por CPF/e-mail no painel |

Contatos de plantão: _preencher com nome/telefone do responsável técnico e do produtor_.

## 8. Encerramento

- [ ] Exportar totais de vendas, cortesias e check-ins do painel.
- [ ] Conciliar `totalEntries` (check-ins + vendas na porta) com as pulseiras entregues.
- [ ] Revisar todos os alertas (`status=all`) e registrar decisões.
- [ ] Confirmar pedidos `PAID_LATE` pendentes de decisão e estornos marcados.
- [ ] Registrar incidentes e conflitos no relatório do evento.
- [ ] Fazer backup/verificação do banco PostgreSQL.

## 9. Referência rápida de endpoints

Todos exigem JWT `ORGANIZER|PLATFORM_ADMIN` e escopo de tenant; respostas usam
`Cache-Control: no-store`.

| Ação | Endpoint |
|---|---|
| Painel (ETag/304) | `GET /api/v1/organizer/events/{eventId}/dashboard` |
| Listar pedidos | `GET /api/v1/organizer/events/{eventId}/orders` |
| Reenviar e-mail | `POST /api/v1/organizer/events/{eventId}/orders/{orderId}/resend-email` |
| Resolver `PAID_LATE` | `POST /api/v1/organizer/events/{eventId}/orders/{orderId}/resolve-late-payment` |
| Listar/emitir ingressos | `GET|POST /api/v1/organizer/events/{eventId}/tickets` |
| Cancelar/reenviar ingresso | `POST /api/v1/organizer/events/{eventId}/tickets/{ticketId}/cancel|resend` |
| Alertas | `GET /api/v1/organizer/events/{eventId}/checkin-alerts` |
| Confirmar alerta | `POST /api/v1/organizer/events/{eventId}/checkin-alerts/{id}/acknowledge` |
