package br.com.fasttique.notification;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.sales.domain.EmailStatus;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.pdf.TicketPdfRenderer;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sends the order PDF and Magic Link after payment confirmation commit (T081)
 * and exposes failed-delivery observability for organizer contingency (T087).
 * Failures are persisted on {@link Order} and never block the Magic Link.
 */
@Service
public class TransactionalEmailService {

    private static final Logger log = LoggerFactory.getLogger(TransactionalEmailService.class);

    private final OrderRepository orderRepository;
    private final EventRepository eventRepository;
    private final TicketRepository ticketRepository;
    private final TicketPdfRenderer pdfRenderer;
    private final BrevoEmailClient brevoClient;
    private final ObjectProvider<TransactionalEmailService> selfProvider;
    private final String frontendUrl;

    public TransactionalEmailService(OrderRepository orderRepository,
                                     EventRepository eventRepository,
                                     TicketRepository ticketRepository,
                                     TicketPdfRenderer pdfRenderer,
                                     BrevoEmailClient brevoClient,
                                     ObjectProvider<TransactionalEmailService> selfProvider,
                                     @Value("${app.frontend-url:http://localhost:4321}") String frontendUrl) {
        this.orderRepository = orderRepository;
        this.eventRepository = eventRepository;
        this.ticketRepository = ticketRepository;
        this.pdfRenderer = pdfRenderer;
        this.brevoClient = brevoClient;
        this.selfProvider = selfProvider;
        this.frontendUrl = frontendUrl.replaceAll("/$", "");
    }

    /**
     * Schedules async delivery strictly after the enclosing transaction commits
     * so the async worker always sees the {@code PAID} order and issued tickets.
     */
    public void scheduleOrderTicketsEmail(UUID orderId) {
        scheduleOrderTicketsEmail(orderId, null);
    }

    public void scheduleOrderTicketsEmail(UUID orderId, String overrideToEmail) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    selfProvider.getObject().sendOrderTicketsAsync(orderId, overrideToEmail);
                }
            });
        } else {
            selfProvider.getObject().sendOrderTicketsAsync(orderId, overrideToEmail);
        }
    }

    @Async
    public void sendOrderTicketsAsync(UUID orderId) {
        sendOrderTickets(orderId);
    }

    @Async
    public void sendOrderTicketsAsync(UUID orderId, String overrideToEmail) {
        sendOrderTickets(orderId, overrideToEmail);
    }

    /**
     * Schedules the courtesy/VIP ticket e-mail (QR only) after the issuing
     * transaction commits so the ticket row is visible to the async worker.
     */
    public void scheduleCourtesyEmail(UUID ticketId, String overrideToEmail) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    selfProvider.getObject().sendCourtesyEmailAsync(ticketId, overrideToEmail);
                }
            });
        } else {
            selfProvider.getObject().sendCourtesyEmailAsync(ticketId, overrideToEmail);
        }
    }

    @Async
    public void sendCourtesyEmailAsync(UUID ticketId, String overrideToEmail) {
        sendCourtesyEmail(ticketId, overrideToEmail);
    }

    public boolean sendCourtesyEmail(UUID ticketId, String overrideToEmail) {
        Ticket ticket = ticketRepository.findById(ticketId).orElse(null);
        if (ticket == null || ticket.getIssuanceMode() != IssuanceMode.QR
                || ticket.getAccessToken() == null) {
            return false;
        }
        String recipient = (overrideToEmail != null && !overrideToEmail.isBlank())
                ? overrideToEmail.trim().toLowerCase()
                : ticket.getHolderEmail();
        if (recipient == null || recipient.isBlank()) {
            return false;
        }
        Event event = eventRepository.findById(ticket.getEventId()).orElse(null);
        if (event == null) {
            return false;
        }

        try {
            byte[] pdf = pdfRenderer.render(new TicketPdfRenderer.TicketBook(
                    event.getTitle(),
                    event.getStartsAt(),
                    event.getTimezone(),
                    event.getVenueName(),
                    event.getVenueAddress(),
                    event.getCity(),
                    ticket.getHolderName(),
                    List.of(new TicketPdfRenderer.TicketPage(
                            ticket.getTicketIndex(), ticket.getCategory().name(), ticket.getQrToken()))));

            String magicLink = frontendUrl + "/ingresso/" + ticket.getAccessToken();
            String subject = "Seu ingresso para " + event.getTitle();
            String html = buildCourtesyHtml(event.getTitle(), ticket.getHolderName(), magicLink);

            brevoClient.sendWithAttachment(recipient, ticket.getHolderName(), subject, html,
                    "ingresso-" + event.getSlug() + ".pdf", pdf);
            return true;
        } catch (BrevoEmailClient.DeliveryException exception) {
            log.warn("Falha ao enviar e-mail da cortesia {}: {}", ticketId, exception.getMessage());
            return false;
        } catch (RuntimeException exception) {
            log.warn("Erro inesperado ao preparar e-mail da cortesia {}: {}", ticketId,
                    exception.getMessage());
            return false;
        }
    }

    public boolean sendOrderTickets(UUID orderId) {
        return sendOrderTickets(orderId, null);
    }

    public boolean sendOrderTickets(UUID orderId, String overrideToEmail) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.PAID) {
            return false;
        }
        List<Ticket> tickets = ticketRepository.findByOrderIdOrderByTicketIndexAsc(order.getId());
        if (tickets.isEmpty()) {
            return false;
        }
        Event event = eventRepository.findById(order.getEventId()).orElse(null);
        if (event == null) {
            return false;
        }

        String recipient = (overrideToEmail != null && !overrideToEmail.isBlank())
                ? overrideToEmail.trim().toLowerCase()
                : order.getBuyerEmail();

        try {
            List<TicketPdfRenderer.TicketPage> pages = tickets.stream()
                    .map(ticket -> new TicketPdfRenderer.TicketPage(
                            ticket.getTicketIndex(),
                            ticket.getCategory().name(),
                            ticket.getIssuanceMode() == IssuanceMode.QR ? ticket.getQrToken() : null))
                    .toList();
            byte[] pdf = pdfRenderer.render(new TicketPdfRenderer.TicketBook(
                    event.getTitle(),
                    event.getStartsAt(),
                    event.getTimezone(),
                    event.getVenueName(),
                    event.getVenueAddress(),
                    event.getCity(),
                    order.getBuyerName(),
                    pages));

            String magicLink = frontendUrl + "/ingresso/" + order.getAccessToken();
            String subject = "Seus ingressos para " + event.getTitle();
            String html = buildHtml(event.getTitle(), order.getBuyerName(), order.getQuantity(), magicLink);

            BrevoEmailClient.DeliveryResult result = brevoClient.sendWithAttachment(
                    recipient,
                    order.getBuyerName(),
                    subject,
                    html,
                    "ingresso-" + event.getSlug() + ".pdf",
                    pdf);

            order.setEmailStatus(EmailStatus.SENT);
            order.setEmailAttempts((short) Math.min(Short.MAX_VALUE,
                    order.getEmailAttempts() + result.attempts()));
            order.setEmailLastError(null);
            order.setEmailSentAt(Instant.now());
            orderRepository.save(order);
            return true;
        } catch (BrevoEmailClient.DeliveryException exception) {
            log.warn("Falha ao enviar e-mail do pedido {} ({} tentativas): {}",
                    order.getId(), exception.attempts(), exception.getMessage());
            recordFailure(order, exception.attempts(), exception.getMessage());
            return false;
        } catch (RuntimeException exception) {
            log.warn("Erro inesperado ao preparar e-mail do pedido {}: {}",
                    order.getId(), exception.getMessage());
            recordFailure(order, 1, exception.getMessage());
            return false;
        }
    }

    public List<Order> findFailedDeliveries(UUID eventId) {
        return orderRepository.findByEventIdAndEmailStatusOrderByCreatedAtDesc(
                eventId, EmailStatus.FAILED);
    }

    public long countFailedDeliveries(UUID eventId) {
        return orderRepository.countByEventIdAndEmailStatus(eventId, EmailStatus.FAILED);
    }

    private void recordFailure(Order order, int attempts, String message) {
        order.setEmailStatus(EmailStatus.FAILED);
        order.setEmailAttempts((short) Math.min(Short.MAX_VALUE, order.getEmailAttempts() + attempts));
        order.setEmailLastError(truncate(message));
        orderRepository.save(order);
    }

    private String buildHtml(String eventTitle, String buyerName, int quantity, String magicLink) {
        String safeTitle = HtmlUtils.htmlEscape(eventTitle);
        String safeName = HtmlUtils.htmlEscape(buyerName);
        String safeLink = HtmlUtils.htmlEscape(magicLink);
        return """
                <div style="font-family:sans-serif;max-width:560px;margin:0 auto;color:#111827">
                  <h2 style="color:#6d28d9">Pagamento confirmado!</h2>
                  <p>Olá, <strong>%s</strong>.</p>
                  <p>Seus <strong>%d ingresso(s)</strong> para <strong>%s</strong> estão prontos.</p>
                  <p>O PDF com os QR Codes segue anexado neste e-mail. Você também pode abrir pelo link pessoal:</p>
                  <p style="margin:24px 0">
                    <a href="%s" style="background:#7c3aed;color:#ffffff;padding:12px 20px;border-radius:8px;text-decoration:none;font-weight:bold">
                      Abrir meus ingressos
                    </a>
                  </p>
                  <p style="font-size:12px;color:#6b7280">Link direto: %s</p>
                </div>
                """.formatted(safeName, quantity, safeTitle, safeLink, safeLink);
    }

    private String buildCourtesyHtml(String eventTitle, String holderName, String magicLink) {
        String safeTitle = HtmlUtils.htmlEscape(eventTitle);
        String safeName = HtmlUtils.htmlEscape(holderName);
        String safeLink = HtmlUtils.htmlEscape(magicLink);
        return """
                <div style="font-family:sans-serif;max-width:560px;margin:0 auto;color:#111827">
                  <h2 style="color:#6d28d9">Você recebeu um ingresso!</h2>
                  <p>Olá, <strong>%s</strong>.</p>
                  <p>Seu ingresso para <strong>%s</strong> está pronto. O PDF com o QR Code segue anexado.</p>
                  <p style="margin:24px 0">
                    <a href="%s" style="background:#7c3aed;color:#ffffff;padding:12px 20px;border-radius:8px;text-decoration:none;font-weight:bold">
                      Abrir meu ingresso
                    </a>
                  </p>
                  <p style="font-size:12px;color:#6b7280">Link direto: %s</p>
                </div>
                """.formatted(safeName, safeTitle, safeLink, safeLink);
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }
}
