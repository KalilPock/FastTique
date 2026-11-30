package br.com.fasttique.ticketing.web;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.pdf.TicketPdfRenderer;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Optional;

/**
 * Magic Link PDF download for paid orders and courtesy tickets (contracts §3.4).
 * The access token in the path is the only credential.
 */
@RestController
@RequestMapping("/api/v1/public/orders")
public class MagicLinkController {

    private final OrderRepository orderRepository;
    private final TicketRepository ticketRepository;
    private final EventRepository eventRepository;
    private final TicketPdfRenderer pdfRenderer;

    public MagicLinkController(OrderRepository orderRepository,
                               TicketRepository ticketRepository,
                               EventRepository eventRepository,
                               TicketPdfRenderer pdfRenderer) {
        this.orderRepository = orderRepository;
        this.ticketRepository = ticketRepository;
        this.eventRepository = eventRepository;
        this.pdfRenderer = pdfRenderer;
    }

    @GetMapping("/{accessToken}/pdf")
    public ResponseEntity<byte[]> download(@PathVariable String accessToken) {
        Optional<Order> order = orderRepository.findByAccessToken(accessToken);
        RenderedPdf rendered = order.isPresent() ? orderPdf(order.get()) : ticketPdf(accessToken);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename("ingresso-" + rendered.eventSlug() + ".pdf")
                                .build()
                                .toString())
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(rendered.bytes());
    }

    private RenderedPdf orderPdf(Order order) {
        if (order.getStatus() != OrderStatus.PAID) {
            throw DomainException.invalidState("O PDF só está disponível para pedidos pagos.");
        }
        List<Ticket> tickets = ticketRepository.findByOrderIdOrderByTicketIndexAsc(order.getId());
        if (tickets.isEmpty()) {
            throw DomainException.invalidState("Ingressos ainda não foram emitidos.");
        }
        Event event = loadEvent(order.getEventId());
        List<TicketPdfRenderer.TicketPage> pages = tickets.stream()
                .map(this::toPage)
                .toList();
        return new RenderedPdf(event.getSlug(),
                pdfRenderer.render(toBook(event, order.getBuyerName(), pages)));
    }

    private RenderedPdf ticketPdf(String accessToken) {
        Ticket ticket = ticketRepository.findByAccessToken(accessToken)
                .orElseThrow(DomainException::orderNotFound);
        Event event = loadEvent(ticket.getEventId());
        return new RenderedPdf(event.getSlug(),
                pdfRenderer.render(toBook(event, ticket.getHolderName(), List.of(toPage(ticket)))));
    }

    private record RenderedPdf(String eventSlug, byte[] bytes) {
    }

    private Event loadEvent(java.util.UUID eventId) {
        return eventRepository.findById(eventId).orElseThrow(DomainException::eventNotFound);
    }

    private TicketPdfRenderer.TicketPage toPage(Ticket ticket) {
        String qrToken = ticket.getIssuanceMode() == IssuanceMode.QR ? ticket.getQrToken() : null;
        return new TicketPdfRenderer.TicketPage(ticket.getTicketIndex(), ticket.getCategory().name(),
                qrToken);
    }

    private TicketPdfRenderer.TicketBook toBook(Event event, String holderName,
                                                List<TicketPdfRenderer.TicketPage> pages) {
        return new TicketPdfRenderer.TicketBook(event.getTitle(), event.getStartsAt(),
                event.getTimezone(), event.getVenueName(), event.getVenueAddress(), event.getCity(),
                holderName, pages);
    }
}
