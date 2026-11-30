package br.com.fasttique.sales.web;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.util.Cpf;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import br.com.fasttique.sales.service.CheckoutResult;
import br.com.fasttique.sales.service.CheckoutService;
import br.com.fasttique.sales.service.ReservationCommand;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.repository.TicketRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public Pix checkout and Magic Link status (contracts/api-contracts.md §3.2
 * and §3.3). No account, password or login is required.
 */
@RestController
@RequestMapping("/api/v1/public")
public class PublicOrderController {

    private static final int POLL_INTERVAL_MS = 2000;

    private final CheckoutService checkoutService;
    private final OrderRepository orderRepository;
    private final EventRepository eventRepository;
    private final TicketRepository ticketRepository;

    public PublicOrderController(CheckoutService checkoutService,
                                 OrderRepository orderRepository,
                                 EventRepository eventRepository,
                                 TicketRepository ticketRepository) {
        this.checkoutService = checkoutService;
        this.orderRepository = orderRepository;
        this.eventRepository = eventRepository;
        this.ticketRepository = ticketRepository;
    }

    @PostMapping("/events/{slug}/orders")
    public ResponseEntity<CreateOrderResponse> create(@PathVariable String slug,
                                                      @RequestHeader(value = "Idempotency-Key", required = false)
                                                      String idempotencyKey,
                                                      @Valid @RequestBody CreateOrderRequest request) {
        UUID key = parseIdempotencyKey(idempotencyKey);
        String cpf = Cpf.normalize(request.buyer().cpf());
        if (!Cpf.isValid(cpf)) {
            throw new DomainException(DomainErrorCode.INVALID_CPF, "CPF inválido.");
        }

        CheckoutResult result = checkoutService.checkout(new ReservationCommand(
                slug, key, request.quantity(),
                request.buyer().name(), request.buyer().email(), cpf));

        return ResponseEntity.status(result.replayed() ? 200 : 201)
                .cacheControl(CacheControl.noStore())
                .body(toCreateResponse(result));
    }

    @GetMapping("/orders/{accessToken}")
    public ResponseEntity<?> status(@PathVariable String accessToken) {
        Optional<Order> order = orderRepository.findByAccessToken(accessToken);
        if (order.isPresent()) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(toOrderStatus(order.get()));
        }

        Optional<Ticket> ticket = ticketRepository.findByAccessToken(accessToken);
        if (ticket.isPresent()) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(toCourtesyStatus(ticket.get()));
        }

        throw DomainException.orderNotFound();
    }

    private CreateOrderResponse toCreateResponse(CheckoutResult result) {
        Order order = result.order();
        int serviceFee = order.isFeePassToBuyer() ? order.getPlatformFeeCents() : 0;
        PixView pix = order.getPixCopyPaste() == null
                ? null
                : new PixView(order.getPixCopyPaste(), order.getExpiresAt());
        return new CreateOrderResponse(
                order.getId(),
                order.getAccessToken(),
                order.getStatus().name(),
                new LotRef(order.getTicketLotId(), result.lotName()),
                order.getQuantity(),
                order.getUnitPriceCents(),
                order.getSubtotalCents(),
                serviceFee,
                order.getTotalChargedCents(),
                order.getExpiresAt(),
                pix,
                "/api/v1/public/orders/" + order.getAccessToken(),
                POLL_INTERVAL_MS);
    }

    private OrderStatusResponse toOrderStatus(Order order) {
        Event event = eventRepository.findById(order.getEventId())
                .orElseThrow(DomainException::eventNotFound);
        boolean paid = order.getStatus() == OrderStatus.PAID;

        List<TicketItem> tickets = paid
                ? ticketRepository.findByOrderIdOrderByTicketIndexAsc(order.getId()).stream()
                        .map(this::toTicketItem)
                        .toList()
                : (order.getStatus() == OrderStatus.PAID_LATE ? List.of() : null);

        EventSummary eventSummary = paid
                ? new EventSummary(event.getSlug(), event.getTitle(), event.getStartsAt(),
                        new VenueView(event.getVenueName(), event.getCity()))
                : new EventSummary(event.getSlug(), event.getTitle(), null, null);

        HolderView holder = paid
                ? new HolderView(order.getBuyerName(), maskEmail(order.getBuyerEmail()))
                : null;

        PixView pix = order.getStatus() == OrderStatus.PENDING_PAYMENT && order.getPixCopyPaste() != null
                ? new PixView(order.getPixCopyPaste(), order.getExpiresAt())
                : null;

        String pdfUrl = paid ? "/api/v1/public/orders/" + order.getAccessToken() + "/pdf" : null;

        return new OrderStatusResponse("ORDER", order.getId(), order.getStatus().name(),
                order.getExpiresAt(), order.getPaidAt(), order.getTotalChargedCents(), pix,
                eventSummary, holder, paid ? order.getQuantity() : null, tickets, pdfUrl,
                POLL_INTERVAL_MS);
    }

    private CourtesyStatusResponse toCourtesyStatus(Ticket ticket) {
        Event event = eventRepository.findById(ticket.getEventId())
                .orElseThrow(DomainException::eventNotFound);
        EventSummary eventSummary = new EventSummary(event.getSlug(), event.getTitle(),
                event.getStartsAt(), new VenueView(event.getVenueName(), event.getCity()));
        HolderView holder = new HolderView(ticket.getHolderName(), maskEmail(ticket.getHolderEmail()));
        String pdfUrl = ticket.getIssuanceMode() == br.com.fasttique.ticketing.domain.IssuanceMode.QR
                ? "/api/v1/public/orders/" + ticket.getAccessToken() + "/pdf"
                : null;
        return new CourtesyStatusResponse("COURTESY", ticket.getStatus().name(), eventSummary,
                holder, List.of(toTicketItem(ticket)), pdfUrl, POLL_INTERVAL_MS);
    }

    private TicketItem toTicketItem(Ticket ticket) {
        return new TicketItem(ticket.getId(), ticket.getTicketIndex(), ticket.getQrToken(),
                ticket.getStatus().name(), ticket.getCategory().name());
    }

    private UUID parseIdempotencyKey(String value) {
        if (value == null || value.isBlank()) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "O cabeçalho Idempotency-Key é obrigatório.",
                    java.util.Map.of("field", "Idempotency-Key"));
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Idempotency-Key deve ser um UUID.",
                    java.util.Map.of("field", "Idempotency-Key"));
        }
    }

    private String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    public record CreateOrderRequest(
            @NotNull @Min(1) @Max(10) Integer quantity,
            @NotNull @Valid BuyerRequest buyer) {
    }

    public record BuyerRequest(
            @NotBlank @Size(min = 3, max = 120) String name,
            @NotBlank @Email String email,
            @NotBlank String cpf) {
    }

    public record CreateOrderResponse(
            UUID orderId,
            String accessToken,
            String status,
            LotRef lot,
            int quantity,
            int unitPriceCents,
            int subtotalCents,
            int serviceFeeCents,
            int totalCents,
            Instant expiresAt,
            PixView pix,
            String statusUrl,
            int pollIntervalMs) {
    }

    public record LotRef(UUID id, String name) {
    }

    public record PixView(String copyPaste, Instant expiresAt) {
    }

    public record OrderStatusResponse(
            String kind,
            UUID orderId,
            String status,
            Instant expiresAt,
            Instant paidAt,
            int totalCents,
            PixView pix,
            EventSummary event,
            HolderView holder,
            Integer quantity,
            List<TicketItem> tickets,
            String pdfUrl,
            int pollIntervalMs) {
    }

    public record CourtesyStatusResponse(
            String kind,
            String status,
            EventSummary event,
            HolderView holder,
            List<TicketItem> tickets,
            String pdfUrl,
            int pollIntervalMs) {
    }

    public record EventSummary(String slug, String title, Instant startsAt, VenueView venue) {
    }

    public record VenueView(String name, String city) {
    }

    public record HolderView(String name, String emailMasked) {
    }

    public record TicketItem(UUID id, Short index, String qrToken, String status, String category) {
    }
}
