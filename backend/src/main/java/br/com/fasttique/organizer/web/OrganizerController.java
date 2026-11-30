package br.com.fasttique.organizer.web;

import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.organizer.service.ContingencyService;
import br.com.fasttique.organizer.service.CourtesyService;
import br.com.fasttique.organizer.service.DashboardService;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.TicketCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Organizer panel API (contracts/api-contracts.md §6). Access is restricted to
 * {@code ORGANIZER|PLATFORM_ADMIN} by {@code SecurityConfig}; tenant scope is
 * enforced again by each service through {@code TenantGuard}.
 */
@RestController
@RequestMapping("/api/v1/organizer/events/{eventId}")
public class OrganizerController {

    private final DashboardService dashboardService;
    private final CourtesyService courtesyService;
    private final ContingencyService contingencyService;

    public OrganizerController(DashboardService dashboardService,
                               CourtesyService courtesyService,
                               ContingencyService contingencyService) {
        this.dashboardService = dashboardService;
        this.courtesyService = courtesyService;
        this.contingencyService = contingencyService;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<DashboardService.DashboardResponse> dashboard(
            @PathVariable UUID eventId,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        DashboardService.DashboardEnvelope envelope = dashboardService.build(eventId);
        if (dashboardService.matches(ifNoneMatch, envelope.etag())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .header(HttpHeaders.ETAG, envelope.etag())
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, envelope.etag())
                .cacheControl(CacheControl.noStore())
                .body(envelope.dashboard());
    }

    @GetMapping("/orders")
    public ResponseEntity<ContingencyService.OrderList> orders(
            @PathVariable UUID eventId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String emailStatus,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.listOrders(eventId, status, q, emailStatus, limit, cursor));
    }

    @PostMapping("/orders/{orderId}/resend-email")
    public ResponseEntity<ContingencyService.EmailResend> resendOrderEmail(
            @PathVariable UUID eventId,
            @PathVariable UUID orderId,
            @Valid @RequestBody(required = false) ResendEmailRequest request) {
        String toEmail = request == null ? null : request.toEmail();
        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.resendOrderEmail(eventId, orderId, toEmail));
    }

    @PostMapping("/orders/{orderId}/resolve-late-payment")
    public ResponseEntity<ContingencyService.ResolveResult> resolveLatePayment(
            @PathVariable UUID eventId,
            @PathVariable UUID orderId,
            @Valid @RequestBody ResolveLatePaymentRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.resolveLatePayment(
                        eventId, orderId, request.action(), request.note()));
    }

    @GetMapping("/tickets")
    public ResponseEntity<ContingencyService.TicketList> tickets(
            @PathVariable UUID eventId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.listTickets(eventId, category, status, q, limit, cursor));
    }

    @PostMapping("/tickets")
    public ResponseEntity<CourtesyService.IssueResult> issueTickets(
            @PathVariable UUID eventId,
            @Valid @RequestBody IssueTicketsRequest request) {
        List<CourtesyService.Holder> holders = request.holders().stream()
                .map(holder -> new CourtesyService.Holder(holder.name(), holder.cpf(), holder.email()))
                .toList();
        CourtesyService.IssueCommand command = new CourtesyService.IssueCommand(
                request.category(), request.issuanceMode(), request.note(),
                request.sendEmail(), holders);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(courtesyService.issue(eventId, command, currentUserId()));
    }

    @PostMapping("/tickets/{ticketId}/cancel")
    public ResponseEntity<ContingencyService.CancelResult> cancelTicket(
            @PathVariable UUID eventId,
            @PathVariable UUID ticketId,
            @Valid @RequestBody CancelTicketRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.cancelTicket(eventId, ticketId, request.reason()));
    }

    @PostMapping("/tickets/{ticketId}/resend")
    public ResponseEntity<ContingencyService.EmailResend> resendTicket(
            @PathVariable UUID eventId,
            @PathVariable UUID ticketId,
            @Valid @RequestBody(required = false) ResendEmailRequest request) {
        String toEmail = request == null ? null : request.toEmail();
        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.resendTicket(eventId, ticketId, toEmail));
    }

    @GetMapping("/checkin-alerts")
    public ResponseEntity<ContingencyService.AlertList> alerts(
            @PathVariable UUID eventId,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.listAlerts(eventId, status));
    }

    @PostMapping("/checkin-alerts/{alertId}/acknowledge")
    public ResponseEntity<ContingencyService.AlertAck> acknowledgeAlert(
            @PathVariable UUID eventId,
            @PathVariable Long alertId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(contingencyService.acknowledgeAlert(eventId, alertId, currentUserId()));
    }

    private UUID currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return UUID.fromString(jwt.getToken().getSubject());
        }
        throw new DomainException(DomainErrorCode.UNAUTHENTICATED, "Sessão inválida.");
    }

    public record IssueTicketsRequest(
            @NotNull TicketCategory category,
            @NotNull IssuanceMode issuanceMode,
            @NotEmpty @Size(max = 50) List<@Valid HolderRequest> holders,
            String note,
            Boolean sendEmail) {
    }

    public record HolderRequest(
            @NotBlank @Size(min = 3, max = 120) String name,
            String cpf,
            @Email String email) {
    }

    public record ResendEmailRequest(@Email String toEmail) {
    }

    public record ResolveLatePaymentRequest(@NotBlank String action, String note) {
    }

    public record CancelTicketRequest(@NotBlank String reason) {
    }
}
