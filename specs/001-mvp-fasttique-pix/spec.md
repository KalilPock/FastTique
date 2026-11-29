# Feature Specification: MVP Bilheteria Digital Pix-First (FastTique)

**Feature Branch**: `001-mvp-fasttique-pix`

**Created**: 2026-11-29

**Status**: Draft

**Input**: Especificação funcional completa do MVP FastTique para o evento piloto Festival Favo Sonoro (Paranaguá), cobrindo: (1) Página Pública do Evento e Checkout Pix-First com motor de lotes sequenciais; (2) Split de Pagamento e Painel do Organizador (dashboard em tempo real e gestão de cortesias/lista VIP); e (3) Tela Única de Portaria (PWA mobile para 2 celulares simultâneos com leitor QR visual/sonoro, busca Nome/CPF, contador +1/-1 de venda na porta e fallback offline).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Página Pública do Evento e Compra via Pix sem Cadastro (Priority: P1)

Um comprador acessa o link exclusivo do evento (`/e/favo-sonoro`) pelo celular, visualiza a arte/banner, data, local, atrações e os lotes sequenciais do Festival Favo Sonoro (ex.: Lote Promo, 1º Lote, 2º Lote) com indicação clara de status (`Ativo`, `Esgotado` ou `Em breve`). Ele seleciona a quantidade desejada no lote ativo, informa apenas os dados mínimos do titular (nome completo, e-mail e CPF) e gera imediatamente o QR Code Pix (imagem + código Copia e Cola) sem precisar criar conta ou senha.

**Why this priority**: É o fluxo central de geração de receita e conversão do festival. Sem a página pública otimizada e o checkout Pix imediato, não há abertura de vendas em janeiro.

**Independent Test**: Pode ser testado acessando `/e/favo-sonoro`, verificando a exibição de banner, atrações e status dos lotes sequenciais, selecionando 2 ingressos do lote ativo, preenchendo nome/e-mail/CPF, gerando a cobrança Pix, simulando a confirmação do pagamento e validando a liberação de 2 ingressos individuais na tela.

**Acceptance Scenarios**:

1. **Given** que o evento possui lotes sequenciais configurados (Lote Promo, 1º Lote, 2º Lote), **When** o comprador acessa `/e/favo-sonoro`, **Then** visualiza arte/banner, data, local, atrações e todos os lotes com seu respectivo status (`Ativo`, `Esgotado` ou `Em breve`) e preço.
2. **Given** que o Lote Promo atinge estoque zero ou ultrapassa sua data/hora limite, **When** um novo comprador acessa ou atualiza a página do evento, **Then** o Lote Promo passa automaticamente para `Esgotado` e o 1º Lote torna-se automaticamente `Ativo` para compra.
3. **Given** que o comprador seleciona a quantidade e informa nome, e-mail e CPF válidos, **When** solicita o pagamento via Pix, **Then** o sistema reserva o estoque temporariamente, exibe o QR Code Pix (imagem e Copia e Cola) com o valor total e prazo de expiração, e aguarda a confirmação sem exigir login.
4. **Given** que resta apenas 1 ingresso no lote ativo e dois compradores tentam finalizar a compra simultaneamente, **When** o primeiro comprador obtém a reserva, **Then** o segundo comprador é impedido de comprar além do limite disponível e recebe aviso claro de lote esgotado ou quantidade insuficiente.

---

### User Story 2 - Entrega Imediata do Ingresso Digital (Magic Link, PDF e WhatsApp) (Priority: P2)

Após a confirmação automática do pagamento Pix, o sistema gera um ingresso individual com QR Code único para cada unidade comprada, atualiza a tela de checkout em tempo real exibindo o Magic Link de acesso sem senha (`/ingresso/{accessToken}`), envia automaticamente um e-mail transacional com 1 PDF contendo os dados do comprador, do evento e o QR Code, e disponibiliza um botão para o usuário compartilhar manualmente o link no WhatsApp.

**Why this priority**: Garante que o comprador saia do checkout com o ingresso em mãos imediatamente, reduzindo dúvidas e chamados de suporte antes e durante o festival.

**Independent Test**: Pode ser testado confirmando um pedido Pix de 2 unidades e verificando: (a) atualização automática da tela exibindo os 2 ingressos/Magic Link sem login; (b) recebimento de e-mail transacional com PDF legível contendo dados do evento, titular e QR Code único por ingresso; e (c) acionamento do botão de compartilhamento abrindo o WhatsApp com mensagem e link prontos.

**Acceptance Scenarios**:

1. **Given** que o provedor de pagamentos confirma o Pix de um pedido com N ingressos, **When** a confirmação é processada, **Then** a tela do comprador atualiza automaticamente em segundos exibindo o acesso via Magic Link sem exigir senha, com N ingressos individuais e QR Codes únicos distintos.
2. **Given** que os ingressos foram gerados após confirmação do Pix, **When** o processamento conclui, **Then** o comprador recebe e-mail transacional com PDF contendo dados do evento, nome do titular e QR Code de entrada.
3. **Given** que o comprador visualiza seu ingresso no Magic Link, **When** aciona a opção de salvar/compartilhar no WhatsApp, **Then** abre o compartilhamento nativo (`wa.me`) com o link do ingresso pronto para envio manual pelo próprio usuário.

---

### User Story 3 - Split de Pagamento, Painel do Organizador e Gestão de Cortesias (Priority: P3)

Cada venda via Pix utiliza split nativo para direcionar o valor líquido diretamente à conta do organizador na liquidação, aplicando o motor configurável de taxas da plataforma (5% no evento piloto Festival Favo Sonoro, com snapshot imutável por pedido). O organizador acessa um painel protegido para acompanhar em tempo real faturamento bruto e líquido, ingressos vendidos por lote, cortesias emitidas, vendas na portaria e contagem de check-ins, além de gerenciar Cortesias e Lista VIP (artistas, staff e convidados) e acionar contingência de reenvio/emissão manual.

**Why this priority**: Assegura a viabilidade financeira da plataforma desde o primeiro ingresso, dá visibilidade em tempo real ao produtor do Favo Sonoro e centraliza a emissão de cortesias sem planilhas paralelas.

**Independent Test**: Pode ser testado acessando o painel protegido do organizador, verificando os indicadores atualizados após uma compra em ambiente de testes (faturamento bruto/líquido com split de 5%, contagem por lote) e emitindo uma cortesia com QR Code e uma entrada direta na lista VIP.

**Acceptance Scenarios**:

1. **Given** que o evento piloto possui taxa de plataforma configurada em 5% e recebedor do organizador vinculado, **When** um pedido Pix é criado e pago, **Then** os valores em centavos (bruto, taxa da plataforma, tarifa do gateway e líquido do organizador) são gravados de forma imutável no pedido e liquidados com split nativo.
2. **Given** que o provedor envia notificações repetidas para o mesmo pagamento, **When** o sistema recebe webhooks duplicados, **Then** registra a auditoria bruta, processa a confirmação apenas uma vez (idempotência) e não duplica ingressos nem distorce o painel.
3. **Given** que o organizador está autenticado em seu painel, **When** acessa os indicadores do evento, **Then** visualiza em tempo real o faturamento bruto e líquido, ingressos vendidos por lote, total de cortesias emitidas, vendas registradas na portaria e total de check-ins realizados.
4. **Given** que o organizador precisa credenciar artistas, staff ou convidados VIP, **When** cria uma cortesia pelo painel, **Then** pode emitir um ingresso gratuito com QR Code único (enviável por link/e-mail) ou incluir o nome/CPF diretamente na lista integrada da portaria.

---

### User Story 4 - Tela Única de Portaria (PWA Mobile com Resiliência Offline) (Priority: P4)

Na portaria do festival, até 2 operadores simultâneos acessam uma tela única no navegador do celular contendo: leitor de QR Code pela câmera com feedback visual e sonoro imediato (`Liberado` vs. `Já utilizado` com horário e operador da primeira leitura), busca instantânea por Nome ou CPF (para cortesias, artistas e compradores sem bateria) e contador rápido de "Venda na Porta" (`+1` / `-1`) que consolida o total geral de pessoas que entraram para bater com a entrega de pulseiras. Se a internet falhar ou exceder 2,5 segundos, o app valida contra a cópia local e sincroniza ao reconectar.

**Why this priority**: Garante fluxo rápido na fila, impede fraude por dupla utilização de QR Code e permite fechar a conta de pulseiras entregues ao fim do evento sem depender de papel.

**Independent Test**: Pode ser testado com 2 sessões de operador simultâneas lendo o mesmo QR Code (a primeira libera com alerta visual/sonoro e a segunda bloqueia exibindo horário e operador da primeira leitura), realizando uma busca manual por CPF de cortesia, usando `+1`/`-1` no contador de porta e simulando queda de rede após sincronização prévia.

**Acceptance Scenarios**:

1. **Given** que um ingresso ou cortesia está válido, **When** o operador lê o QR Code pela câmera no modo conectado, **Then** o sistema efetua baixa atômica imediata, emite sinal visual e sonoro de `Liberado` e atualiza a contagem de check-ins.
2. **Given** que um QR Code já foi utilizado, **When** o mesmo ou outro operador tenta lê-lo novamente (inclusive simultaneamente), **Then** o sistema bloqueia a entrada com alerta visual e sonoro de `Já utilizado`, informando o horário exato e o operador que realizou a primeira leitura.
3. **Given** que um artista, convidado VIP ou comprador sem bateria chega à portaria, **When** o operador digita Nome ou CPF na busca instantânea da mesma tela, **Then** localiza o registro e realiza o check-in manual com o mesmo bloqueio contra dupla entrada.
4. **Given** que ocorrem vendas presenciais na portaria, **When** o operador toca em `+1` ou `-1` no contador de "Venda na Porta", **Then** o sistema registra a movimentação e exibe o total consolidado de entradas (check-ins de ingressos + cortesias + vendas na porta) para conferência com as pulseiras entregues.
5. **Given** que a conexão 4G falha ou uma validação ultrapassa 2,5 segundos, **When** o operador lê um QR Code presente no snapshot local sincronizado (atualizado a cada 60s), **Then** valida localmente sem travar a fila, enfileira o check-in e sincroniza em lote na reconexão com registro de alerta em caso de conflito.

---

### Edge Cases

- **Virada simultânea de lote:** Se dois compradores tentarem comprar na exata transição de estoque zero ou data/hora limite entre Lote Promo e 1º Lote, o sistema deve respeitar o preço e a disponibilidade do lote efetivamente reservado sem permitir cobrança com valor do lote anterior esgotado.
- **Expiração de Pix não pago:** Quando uma cobrança Pix expira sem pagamento, os ingressos reservados temporariamente devem retornar automaticamente ao estoque do lote correspondente.
- **Webhook atrasado para cobrança expirada:** Caso uma confirmação chegue após a expiração da reserva, o sistema deve registrar o payload bruto para auditoria e sinalizar tratamento manual sem violar o limite total de estoque do lote.
- **Dupla leitura simultânea em dois celulares:** No modo conectado, apenas a primeira requisição atômica deve ter sucesso; a segunda deve exibir imediatamente o horário e o operador da primeira leitura.
- **Queda prolongada de rede na portaria:** Ingressos comprados na fila durante um apagão de internet podem não estar no snapshot local anterior à queda; o operador deve poder validar por busca/comprovante ou contingência assim que a rede retornar.
- **Falha no envio de e-mail transacional:** Mesmo se o provedor de e-mail falhar momentaneamente, o comprador deve acessar e baixar seu ingresso normalmente pelo Magic Link exibido na tela de checkout, e o organizador pode reenviar pelo painel de contingência.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: O sistema MUST exibir páginas públicas mobile-first por slug (`/e/{slug}`, iniciando com `/e/favo-sonoro`) contendo arte/banner, data, local, atrações e lista de lotes do evento.
- **FR-002**: O sistema MUST implementar motor de lotes sequenciais (ex.: Lote Promo, 1º Lote, 2º Lote) com virada automática por estoque esgotado ou data/hora limite, exibindo claramente o status de cada lote (`Ativo`, `Esgotado`, `Em breve`).
- **FR-003**: O sistema MUST permitir compra rápida via Pix sem exigir criação de conta ou login pelo comprador, solicitando apenas nome completo, e-mail e CPF do titular.
- **FR-004**: O sistema MUST controlar o estoque de cada lote com transações consistentes e travas de concorrência, impedindo venda acima do limite disponível mesmo em compras simultâneas do último ingresso.
- **FR-005**: O sistema MUST gerar cobranças Pix (QR Code em imagem e código Copia e Cola) integradas a provedor com split nativo na origem e atualizar a tela do comprador automaticamente após confirmação via webhook.
- **FR-006**: O sistema MUST calcular todos os valores financeiros em centavos inteiros, aplicando taxa configurável por precedência (`Evento > Organizador > Padrão Global 5%`, iniciando com 5% no Festival Favo Sonoro) e persistindo snapshot imutável do cálculo em cada pedido.
- **FR-007**: O sistema MUST verificar autenticidade/assinatura de todo webhook recebido, registrar o payload JSON bruto em log imutável antes do processamento e garantir idempotência para evitar emissão duplicada de ingressos.
- **FR-008**: Após confirmação do Pix, o sistema MUST gerar 1 ingresso individual por unidade comprada com token opaco único de alta entropia, liberando acesso sem senha via Magic Link (`/ingresso/{accessToken}`), enviando e-mail transacional com PDF (dados do evento, comprador e QR Code) e oferecendo compartilhamento manual via `wa.me`.
- **FR-009**: O sistema MUST isolar todas as entidades de negócio por `organization_id` e `event_id` (estrutura multi-tenant), operando no MVP com onboarding manual (Concierge) de organizações, eventos, lotes e credenciais de split.
- **FR-010**: O sistema MUST disponibilizar painel protegido para o organizador acompanhar em tempo real: faturamento bruto e líquido, ingressos vendidos por lote, total de cortesias emitidas, vendas na portaria e contagem de check-ins realizados.
- **FR-011**: O sistema MUST permitir no painel do organizador a gestão de Cortesias e Lista VIP (artistas, staff e convidados), com opção de gerar ingresso gratuito com QR Code ou incluir diretamente na lista de portaria, além de ferramentas de contingência para reenvio e emissão manual de ingressos.
- **FR-012**: O sistema MUST disponibilizar tela única de portaria (PWA mobile) autenticada para operadores (suportando 2 dispositivos simultâneos), unificando leitor de QR Code pela câmera, busca instantânea por Nome ou CPF e contador rápido de "Venda na Porta" (`+1` / `-1`) com total consolidado de entradas para conferência de pulseiras.
- **FR-013**: A leitura de QR Code na portaria MUST fornecer resposta visual e sonora imediata (`Liberado` vs. `Já utilizado`, exibindo horário e operador da primeira leitura) e executar transição atômica de estado no servidor no modo conectado, bloqueando dupla entrada.
- **FR-014**: A tela de portaria MUST manter snapshot local atualizado a cada 60 segundos; se uma validação exceder 2,5 segundos de timeout, deve validar localmente sem travar a fila, enfileirar o check-in e sincronizar em lote ao reconectar com registro explícito de alerta em conflitos.
- **FR-015**: O sistema MUST excluir explicitamente do MVP: mapa de assentos numerados, revenda ou transferência de ingressos entre usuários, emissão automática de Nota Fiscal (NF-e), cartão de crédito ou boleto, aplicativos nativos em lojas e portal self-service de cadastro para organizadores.

### Key Entities

- **Organização (Organization):** Produtor/organizador do evento; armazena identificação, credenciais de recebimento para split e regra de taxa padrão opcional.
- **Evento (Event):** Pertence a uma Organização; possui título, arte/banner, data, local, atrações, slug único (`/e/{slug}`), status de publicação e regra de taxa específica opcional.
- **Lote (TicketLot):** Pertence a um Evento; define nome (ex.: Lote Promo, 1º Lote), ordem sequencial, preço em centavos, capacidade total, saldo disponível, data/hora limite e status calculado (`Ativo`, `Esgotado`, `Em breve`).
- **Pedido (Order):** Registra uma compra vinculada a Evento e Lote; contém dados do comprador (nome, e-mail, CPF), quantidade, estado do pagamento, referência da cobrança Pix e snapshot imutável dos valores e taxas em centavos.
- **Ingresso (Ticket):** Pertence a um Pedido ou a uma Cortesia/Lista VIP; possui token opaco único de QR Code, Magic Link, categoria (pago, cortesia, artista, staff, VIP), status (`VALID`, `CHECKED_IN`, `CANCELLED`), data/hora e identificador do operador que realizou o check-in.
- **Registro de Webhook (WebhookLog):** Log imutável das notificações recebidas do provedor de pagamentos com payload bruto, status de validação de assinatura e resultado do processamento.
- **Movimentação de Venda na Porta (DoorSaleEntry):** Registro incremental (`+1` / `-1`) de vendas presenciais na portaria vinculado ao evento e operador, somado aos check-ins para conciliação de pulseiras.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Compradores concluem a seleção do lote até a exibição do QR Code Pix em menos de 60 segundos no celular, sem criação de conta.
- **SC-002**: 100% dos pedidos pagos atualizam a tela de checkout e liberam o Magic Link dos ingressos em até 10 segundos após o recebimento da confirmação pelo provedor de pagamentos.
- **SC-003**: 0% de divergência financeira (0 centavos de erro) no cálculo do split de 5% da plataforma e repasse líquido ao organizador em todos os pedidos confirmados.
- **SC-004**: 0 ocorrências de venda acima do estoque do lote e 0 ocorrências de dupla entrada permitida em leituras simultâneas entre 2 dispositivos conectados.
- **SC-005**: Operadores de portaria obtêm feedback visual e sonoro em menos de 3 segundos por leitura em rede normal ou via fallback local quando a rede ultrapassar 2,5 segundos.
- **SC-006**: Painel do organizador reflete em tempo real (até 5 segundos de defasagem) faturamento bruto/líquido, vendas por lote, cortesias, vendas na porta e total consolidado de entradas batendo com o total de pulseiras.

## Assumptions

- **Precedência da Constituição sobre Taxa do Piloto:** Embora o texto de solicitação tenha mencionado "0% no piloto", a Constituição ratificada do projeto (`.specify/memory/constitution.md`, Princípio II) prevalece e define que **a plataforma cobra 5% já no evento piloto Festival Favo Sonoro**, mantendo o motor configurável por evento para futuros clientes.
- **Onboarding Concierge:** Organização, evento Favo Sonoro, lotes sequenciais, credenciais de split e usuários operadores/organizador serão configurados internamente pela equipe antes da abertura das vendas, sem telas públicas de cadastro de produtores.
- **Capacidade Operacional do Piloto:** Público estimado de até 500 pessoas e até 2 celulares operando simultaneamente na portaria.
- **Entrega via WhatsApp:** O compartilhamento no WhatsApp ocorre apenas por ação manual do comprador via link padrão (`wa.me`), sem envio automatizado via API paga.
