# Runbook do Evento — Festival Favo Sonoro

**Feature**: `001-mvp-fasttique-pix`
**Scope**: operação da noite do evento (portaria, contingência financeira, suporte).

> Skeleton — será completado em T104/T132 após a implementação das telas e endpoints.

## 1. Antes da abertura dos portões

- [ ] Confirmar `/actuator/health` e `/actuator/health/readiness` em `UP`
- [ ] Verificar UptimeRobot e alertas no Discord
- [ ] Abrir a PWA da portaria nos 2 celulares e confirmar snapshot atualizado
- [ ] Testar leitura de um QR de teste em cada dispositivo
- [ ] Confirmar contador de vendas na porta em zero
- [ ] Conferir bateria, rede 4G e plano de dados dos dispositivos

## 2. Portaria

### Leitura de QR Code
1. Abrir `/portaria` e permitir o uso da câmera (HTTPS obrigatório).
2. Ler o QR do ingresso.
3. Resultado esperado: `ADMITTED` (verde + som de liberado).
4. `ALREADY_USED` exibe horário e operador da primeira leitura.
5. Em caso de falha de câmera, usar busca manual por CPF/nome.

### Queda de rede (offline)
1. O app valida localmente contra o snapshot e enfileira o check-in.
2. `SyncStatus` mostra online/offline, fila e último sync.
3. Ao reconectar, a fila é sincronizada em lote.
4. Conflitos aparecem como alerta explícito (`CONFLICT_*`) e devem ser revisados no painel.

## 3. Contingência financeira

### Reenvio de e-mail
1. Login no painel (`/painel`) como `ORGANIZER`.
2. Abrir Ordens, localizar o pedido e usar "Reenviar e-mail".
3. Opcionalmente informar um e-mail alternativo.

### Emissão manual / pagamento tardio (`PAID_LATE`)
1. Abrir Ordens > filtro `PAID_LATE`.
2. Escolher `ISSUE` (emitir ingressos se houver estoque) ou `MARK_REFUNDED`.
3. `STOCK_UNAVAILABLE` exige decisão manual do produtor.

### Estorno / cancelamento
1. Estornar no painel do Mercado Pago.
2. Confirmar pedido `REFUNDED` e ingressos `VALID` → `CANCELLED`.
3. Se houver ingresso `CHECKED_IN`, revisar o alerta antes de qualquer ação.

## 4. Escalonamento

| Severidade | Situação | Ação |
|---|---|---|
| P1 | Backend fora / health DOWN | Acionar responsável técnico; checar logs e `docker compose ps` |
| P1 | Webhook não confirma pagamentos | Verificar túnel/HTTPS, `webhook_logs`, reconsulta do pagamento |
| P2 | E-mail não envia | Magic Link na tela + reenvio pelo painel |
| P2 | Conflito de check-in offline | Revisar `checkin-alerts` e decidir liberação manual |
| P3 | Dúvida de comprador | Consultar pedido por CPF/e-mail no painel |

## 5. Encerramento

- [ ] Exportar totais de vendas, cortesias e check-ins
- [ ] Conciliar contador da porta com pulseiras entregues
- [ ] Registrar incidentes e conflitos no relatório do evento
- [ ] Fazer backup/verificação do banco PostgreSQL
