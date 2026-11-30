# Technical Research & Architectural Decisions: FastTique MVP

**Feature**: `001-mvp-fasttique-pix`
**Date**: 2026-11-29
**Status**: Ready for Tasks

---

## 1. Critical Open Item (R1): Validação de Split Pix no Mercado Pago vs. Plano B (Efí)

Antes de implementar o adaptador concreto de pagamentos, executar este checklist de validação no ambiente de testes (e com uma transação real de R$ 1,00 entre duas contas distintas) para eliminar qualquer bloqueio de liquidação:

- [ ] **Fluxo OAuth Marketplace:** Confirmar geração e renovação automática (`refresh_token`) do `access_token` da conta do organizador (Favo Sonoro) vinculada à aplicação FastTique.
- [ ] **Split Pix com `application_fee`:** Criar cobrança via `POST /v1/payments` (`payment_method_id: "pix"`) usando o `access_token` OAuth do organizador e enviando o parâmetro `application_fee` (5% em reais/centavos).
- [ ] **Liquidação via Banco Externo (Ponto Crítico):** Pagar o QR Code Pix gerado a partir de uma conta bancária externa (ex.: Nubank, Inter, Itaú ou BB) e confirmar que:
  1. O pagamento não é rejeitado por regra de saldo interno.
  2. A comissão da plataforma (`application_fee`) cai integralmente na conta Mercado Pago do FastTique.
  3. O valor líquido (`total - taxa_plataforma - tarifa_mp`) cai imediatamente na conta Mercado Pago do organizador.
- [ ] **Assinatura do Webhook (`x-signature`):** Validar localmente o cálculo HMAC-SHA256 usando o template `id:{data.id};request-id:{x-request-id};ts:{ts};` contra a chave secreta configurada no painel de Webhooks.
- [ ] **Critério de Acionamento do Plano B (Efí):** Caso o Mercado Pago imponha restrição de saldo para `application_fee` em Pix externo ou o fluxo OAuth gere atrito operacional para o organizador, trocar apenas a implementação da interface `PaymentGateway` para a **API Pix da Efí** (que realiza split nativo via `identificadorConta` sem exigir OAuth do recebedor).

---

## 2. Decisões Técnicas Consolidadas

| Domínio | Decisão Escolhida | Justificativa & Trade-offs |
| :--- | :--- | :--- |
| **Controle de Concorrência & Taxas** | Exclusivo na camada de serviço **Java** (`@Transactional` + `@Lock(LockModeType.PESSIMISTIC_WRITE)`) | Evita duplicação de regra de negócio em PL/pgSQL na migration `V3` e elimina necessidade de testes de paridade SQL/Java. O `SELECT ... FOR UPDATE` no lote garante virada atômica sem overselling. |
| **Repasse de Taxa Padrão** | `fee_pass_to_buyer = false` (organizador absorve os 5%) | Mantém o preço redondo do lote no checkout (ex.: R$ 30,00 sem acréscimo na tela final), maximizando conversão no mobile. O campo permanece configurável por evento para futuros produtores. |
| **Reserva Temporária (Hold)** | `10 minutos` (sincronizado com `date_of_expiration` do Pix) | Tempo suficiente para o comprador copiar o código Pix e pagar no app do banco sem prender estoque indefinidamente. Job agendado libera lotes expirados a cada 1 minuto. |
| **Proteção Anti-Abuso no Checkout** | Máx. `6 ingressos` por pedido e máx. `2 pedidos PENDING` simultâneos por CPF | Impede bloqueio artificial de estoque de lotes promocionais sem exigir login ou CAPTCHA complexo. |
| **Aritmética Financeira** | Inteiros em centavos (`BIGINT` / `INTEGER`) com snapshot imutável no `Order` | Garante 0 centavos de divergência e preserva o histórico financeiro de pedidos antigos caso a taxa do evento seja alterada posteriormente. |
| **Banco de Dados & Migrations** | **Supabase (PostgreSQL)** gerenciado via **Flyway** (`V1`, `V2`, `V3`) | Zero custo inicial, backups automáticos e controle versionado de schema. |
| **E-mail Transacional** | **Brevo API** (anexando PDF gerado em memória) | Plano gratuito cobre até 300 e-mails/dia (suficiente para o volume do piloto) com boa entregabilidade. O Magic Link na tela garante acesso imediato mesmo em caso de atraso de e-mail. |
| **Resiliência na Portaria (PWA)** | Snapshot local em IndexedDB a cada `60s` + timeout de rede de `2.5s` | Se o 4G falhar na porta, o leitor valida contra o snapshot local sem travar a fila e enfileira o check-in para sincronização em lote na reconexão. |