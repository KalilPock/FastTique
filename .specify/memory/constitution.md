<!--
Sync Impact Report:
- Version change: template → 1.0.0
- Modified principles: Initial ratification — created Core Principles I through VI
- Added sections: Stack Tecnológica e Infraestrutura, Fluxo de Desenvolvimento e Gates de Qualidade, Governance
- Removed sections: None
- Follow-up TODOs: None
-->

# FastTique Constitution

## Core Principles

### I. Checkout Pix-First & Acesso Sem Atrito

O fluxo de compra DEVE ser mobile-first, otimizado para conexões 4G instáveis e concluído exclusivamente via Pix, sem exigir criação de conta, senha ou login por parte do comprador. Páginas públicas de eventos DEVEM ser entregues como HTML estático ultra-leve, isolando a interatividade apenas nas ilhas necessárias ao checkout Pix e à portaria. Após a confirmação do pagamento via webhook, o sistema DEVE liberar o ingresso imediatamente na tela de checkout (via polling) por meio de um Magic Link único (`/ingresso/{accessToken}`), disparar e-mail transacional com 1 PDF contendo os dados do comprador, do evento e o QR Code gerado em memória, e oferecer botão de compartilhamento manual via `wa.me` sem automação paga de WhatsApp.

### II. Split Pix Nativo & Motor de Taxas Configurável

A integração com provedores de pagamento DEVE ser abstraída via Strategy Pattern (`PaymentGatewayPort`), priorizando Mercado Pago (Split) ou Efí para o piloto. Todo gateway escolhido DEVE atender a quatro critérios inegociáveis: (1) tarifa Pix puramente percentual (~0,99%–1,19%) sem custo fixo elevado que comprometa ingressos de R$ 15–30; (2) split na origem com liquidação D+0 direta na conta do organizador; (3) onboarding ágil para recebedores CPF/MEI; e (4) webhooks autenticados com ambiente Sandbox. Todos os cálculos monetários DEVEM operar estritamente em centavos (inteiros). A plataforma DEVE cobrar 5% de taxa já no evento piloto (Festival Favo Sonoro), suportada por um motor configurável (taxa percentual, fixa por ingresso ou híbrida, com `min_fee_cents` e toggle de absorção/repasse ao comprador) resolvido por precedência (`Evento > Organizador > Padrão Global 5%`) e persistido como snapshot imutável em cada pedido.

### III. Arquitetura Multi-Tenant com Onboarding Concierge

O modelo de dados e as APIs DEVEM nascer estruturalmente Multi-tenant (*Shared Database, Shared Schema*), com isolamento lógico obrigatório por `organization_id` e `event_id` em todas as entidades de negócio e roteamento público por slug (`/e/{slug}`, iniciando com `/e/favo-sonoro`). No MVP, o onboarding de organizadores, eventos, lotes e credenciais de split DEVE operar em modo Concierge (setup manual via seed ou painel administrativo interno), sendo proibido construir fluxos de cadastro self-service para organizadores antes da validação do piloto.

### IV. Integridade Transacional & Portaria Online-First com Fallback

A reserva e baixa de estoque de ingressos DEVEM ser protegidas por transações ACID (`@Transactional`) e travas de concorrência (`@Lock`) no PostgreSQL para impedir venda duplicada do último ingresso. A portaria DEVE operar em uma tela única PWA unificando leitor de QR Code pela câmera, lista de cortesias/artistas, contador rápido de vendas na porta (para conciliação com entrega de pulseiras) e busca manual por CPF ou nome. Os QR Codes DEVEM conter um token opaco único de alta entropia (`SecureRandom` / `UUIDv4`). No fluxo normal, cada leitura DEVE executar um `UPDATE` atômico (`WHERE status = 'VALID'`) no PostgreSQL, garantindo bloqueio estrito contra dupla entrada em múltiplos dispositivos simultâneos. Para resiliência em quedas de 4G, o PWA DEVE manter um snapshot local leve atualizado a cada 60s; caso uma requisição exceda 2,5s de timeout, o app DEVE validar localmente, enfileirar o check-in e sincronizar em lote na reconexão com tolerância e registro explícito de alerta em caso de conflito.

### V. Disciplina Radical de Escopo MVP (YAGNI)

Para garantir a entrega funcional antes da abertura de vendas do Festival Favo Sonoro em janeiro, o MVP DEVE manter interface mínima focada exclusivamente no ciclo compra-ingresso-portaria de um único evento ativo inicial. Ficam explicitamente PROIBIDOS no MVP: mapa de assentos numerados, revenda ou transferência de ingressos entre usuários, emissão automática de Nota Fiscal (NF-e), meios de pagamento além do Pix (cartão de crédito ou boleto), aplicativos nativos em lojas (App Store/Play Store) e portal self-service de cadastro para novos organizadores.

### VI. Gates Financeiros, Auditoria & Observabilidade

Nenhuma alteração envolvendo fluxo financeiro ou portaria PODE ir para produção sem aprovação em testes automatizados cirúrgicos cobrindo: cálculo exato do split de 5% em centavos, idempotência de webhook Pix, concorrência na compra do último ingresso e transição atômica de check-in (`VALID -> CHECKED_IN`). Todo webhook recebido DEVE ter sua assinatura/token verificada e seu payload JSON bruto persistido em tabela imutável (`webhook_logs`) antes de qualquer processamento de negócio. Em produção, a API DEVE expor health check monitorado (`/actuator/health`), enviar alertas instantâneos de erros 500 para canal dedicado (Discord/Telegram) e disponibilizar ferramentas administrativas de contingência para reenvio e emissão manual de ingressos na portaria.

## Stack Tecnológica e Infraestrutura

- **Frontend:** Astro + Tailwind CSS + Ilhas React (TypeScript), hospedado na Netlify com deploy contínuo via Git, CDN global e SSL automático.
- **Backend:** Java 21 + Spring Boot 3 (Spring Web com Virtual Threads, Spring Security/JWT e Spring Data JPA), com geração de PDF em memória via OpenPDF + ZXing e envio de e-mails transacionais via API REST do Resend ou Brevo.
- **Banco de Dados:** PostgreSQL gerenciado (Neon ou Supabase), isolado da VM da aplicação com backups automáticos e garantia ACID para auditoria financeira.
- **Hospedagem Backend:** Oracle Cloud Infrastructure (OCI Always Free) em instância Ubuntu 24.04 ARM64 (`VM.Standard.A1.Flex`), executando containers via Docker Compose com Caddy como reverse proxy (HTTPS automático obrigatório para webhooks Pix) e operação contínua sem cold start.

## Fluxo de Desenvolvimento e Gates de Qualidade

1. **CI/CD Bloqueante:** O pipeline no GitHub Actions DEVE executar a suíte de testes automatizados do Spring Boot e bloquear automaticamente o deploy na VM Oracle Cloud em caso de falha.
2. **Validação em Sandbox:** Antes da virada para produção com dinheiro real, toda integração de pagamento DEVE passar por checklist obrigatório de validação ponta a ponta no ambiente Sandbox do gateway (geração de Pix, webhook autenticado, split e emissão de PDF).
3. **Observabilidade Contínua:** Monitoramento externo ativo via UptimeRobot no endpoint `/actuator/health`, acompanhado de alertas de erro crítico (HTTP 500) em tempo real e rotina de contingência operacional durante o evento.

## Governance

Esta Constituição prevalece sobre quaisquer práticas informais, decisões ad-hoc ou documentos derivados durante o ciclo de desenvolvimento do FastTique. Emendas a estes princípios exigem justificativa explícita, atualização deste documento e revisão de impacto sobre especificações e planos ativos.

O versionamento segue Semantic Versioning (`MAJOR.MINOR.PATCH`): incrementos `MAJOR` indicam remoção ou redefinição incompatível de princípios; incrementos `MINOR` adicionam novos princípios ou expandem regras de governança; incrementos `PATCH` cobrem esclarecimentos e ajustes textuais sem alteração semântica. Toda revisão de código, especificação (`/speckit-specify`) e plano técnico (`/speckit-plan`) DEVE verificar conformidade estrita com estes princípios antes de ser aprovada.

**Version**: 1.0.0 | **Ratified**: 2026-11-29 | **Last Amended**: 2026-11-29
