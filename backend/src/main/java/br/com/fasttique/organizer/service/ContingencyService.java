package br.com.fasttique.organizer.service;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.repository.UserRepository;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.catalog.repository.TicketLotRepository;
import br.com.fasttique.checkin.domain.CheckInAttempt;
import br.com.fasttique.checkin.domain.CheckInResult;
import br.com.fasttique.checkin.repository.CheckInAttemptRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantGuard;
import br.com.fasttique.notification.TransactionalEmailService;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.repository.OrderRepository;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import br.com.fasttique.ticketing.service.TicketIssuanceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Organizer contingency tools (contracts/api-contracts.md §6.2–6.6): resend the
 * transactional e-mail, resolve a late payment ({@code ISSUE|MARK_REFUNDED}),
 * cancel/resend tickets and acknowledge door conflicts. Every query starts with
 * {@link TenantGuard#requireEvent(UUID)} and re-checks the event on the loaded
 * row, so one tenant can never read or mutate another tenant's data (T105).
 */
@Service
public class ContingencyService {

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;

    private static final List<CheckInResult> CONFLICT_RESULTS = List.of(
            CheckInResult.CONFLICT_DUPLICATE,
            CheckInResult.CONFLICT_UNKNOWN_TOKEN,
            CheckInResult.CONFLICT_CANCELLED);

    private final OrderRepository orderRepository;
    private final TicketRepository ticketRepository;
    private final TicketLotRepository ticketLotRepository;
    private final CheckInAttemptRepository checkInAttemptRepository;
    private final UserRepository userRepository;
    private final TicketIssuanceService ticketIssuanceService;
    private final TransactionalEmailService transactionalEmailService;
    private final TenantGuard tenantGuard;

    public ContingencyService(OrderRepository orderRepository,
                              TicketRepository ticketRepository,
                              TicketLotRepository ticketLotRepository,
                              CheckInAttemptRepository checkInAttemptRepository,
                              UserRepository userRepository,
                              TicketIssuanceService ticketIssuanceService,
                              TransactionalEmailService transactionalEmailService,
                              TenantGuard tenantGuard) {
        this.orderRepository = orderRepository;
        this.ticketRepository = ticketRepository;
        this.ticketLotRepository = ticketLotRepository;
        this.checkInAttemptRepository = checkInAttemptRepository;
        this.userRepository = userRepository;
        this.ticketIssuanceService = ticketIssuanceService;
        this.transactionalEmailService = transactionalEmailService;
        this.tenantGuard = tenantGuard;
    }

    public OrderList listOrders(UUID eventId, String status, String q, String emailStatus,
                                Integer limit, String cursor) {
        tenantGuard.requireEvent(eventId);
        String statusFilter = trimToNull(status);
        String emailFilter = trimToNull(emailStatus);
        String needle = normalizeSearch(q);
        String digits = digitsOnly(q);

        List<Order> filtered = orderRepository.findByEventIdOrderByCreatedAtDesc(eventId).stream()
                .filter(order -> statusFilter == null
                        || order.getStatus().name().equalsIgnoreCase(statusFilter))
                .filter(order -> emailFilter == null
                        || order.getEmailStatus().name().equalsIgnoreCase(emailFilter))
                .filter(order -> matchesOrder(order, needle, digits))
                .toList();

        int pageSize = normalizeLimit(limit);
        int offset = decodeCursor(cursor);
        int from = Math.min(offset, filtered.size());
        int to = Math.min(from + pageSize, filtered.size());
        List<Order> page = filtered.subList(from, to);

        Map<UUID, String> lotNames = ticketLotRepository
                .findByEventIdOrderBySequenceOrderAsc(eventId).stream()
                .collect(Collectors.toMap(TicketLot::getId, TicketLot::getName));

        List<OrderItem> items = page.stream()
                .map(order -> new OrderItem(
                        order.getId(),
                        order.getCreatedAt(),
                        order.getStatus().name(),
                        order.getBuyerName(),
                        maskEmail(order.getBuyerEmail()),
                        maskCpf(order.getBuyerCpf()),
                        order.getQuantity(),
                        order.getTotalChargedCents(),
                        lotNames.get(order.getTicketLotId()),
                        order.getEmailStatus().name(),
                        order.getAccessToken()))
                .toList();

        String next = to < filtered.size() ? encodeCursor(to) : null;
        return new OrderList(items, next);
    }

    public EmailResend resendOrderEmail(UUID eventId, UUID orderId, String toEmail) {
        tenantGuard.requireEvent(eventId);
        Order order = orderRepository.findByIdAndEventId(orderId, eventId)
                .orElseThrow(DomainException::orderNotFound);
        if (order.getStatus() != OrderStatus.PAID) {
            throw DomainException.invalidState("Só é possível reenviar o e-mail de pedidos pagos.");
        }
        transactionalEmailService.scheduleOrderTicketsEmail(orderId, trimToNull(toEmail));
        return new EmailResend("NOT_SENT");
    }

    @Transactional
    public ResolveResult resolveLatePayment(UUID eventId, UUID orderId, String action, String note) {
        tenantGuard.requireEvent(eventId);
        Order order = orderRepository.lockById(orderId)
                .orElseThrow(DomainException::orderNotFound);
        if (!order.getEventId().equals(eventId)) {
            throw DomainException.orderNotFound();
        }
        if (order.getStatus() != OrderStatus.PAID_LATE) {
            throw DomainException.invalidState("Pedido não está em pagamento tardio (PAID_LATE).");
        }

        String normalizedAction = action == null ? "" : action.trim().toUpperCase();
        if ("ISSUE".equals(normalizedAction)) {
            TicketLot lot = ticketLotRepository.lockById(order.getTicketLotId())
                    .orElseThrow(DomainException::eventNotFound);
            if (lot.getAvailableStock() < order.getQuantity()) {
                throw new DomainException(DomainErrorCode.STOCK_UNAVAILABLE,
                        "Lote sem saldo suficiente para emitir os ingressos.",
                        Map.of("availableInLot", lot.getAvailableStock(),
                                "required", order.getQuantity()));
            }
            lot.setAvailableStock(lot.getAvailableStock() - order.getQuantity());
            ticketLotRepository.save(lot);
            order.setStatus(OrderStatus.PAID);
            orderRepository.save(order);
            ticketIssuanceService.issueForOrder(order);
            transactionalEmailService.scheduleOrderTicketsEmail(order.getId());
            return new ResolveResult(order.getId(), order.getStatus().name(), order.getQuantity());
        }

        if ("MARK_REFUNDED".equals(normalizedAction)) {
            order.setStatus(OrderStatus.REFUNDED);
            orderRepository.save(order);
            return new ResolveResult(order.getId(), order.getStatus().name(), 0);
        }

        throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                "Ação inválida. Use ISSUE ou MARK_REFUNDED.");
    }

    public TicketList listTickets(UUID eventId, String category, String status, String q,
                                  Integer limit, String cursor) {
        tenantGuard.requireEvent(eventId);
        String categoryFilter = trimToNull(category);
        String statusFilter = trimToNull(status);
        String needle = normalizeSearch(q);
        String digits = digitsOnly(q);

        List<Ticket> filtered = ticketRepository.findByEventIdOrderByCreatedAtDesc(eventId).stream()
                .filter(ticket -> categoryFilter == null
                        || ticket.getCategory().name().equalsIgnoreCase(categoryFilter))
                .filter(ticket -> statusFilter == null
                        || ticket.getStatus().name().equalsIgnoreCase(statusFilter))
                .filter(ticket -> matchesTicket(ticket, needle, digits))
                .toList();

        int pageSize = normalizeLimit(limit);
        int offset = decodeCursor(cursor);
        int from = Math.min(offset, filtered.size());
        int to = Math.min(from + pageSize, filtered.size());
        List<Ticket> page = filtered.subList(from, to);

        Map<UUID, String> operatorNames = operatorNames(page.stream()
                .map(Ticket::getCheckedInBy)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet()));

        List<TicketItem> items = page.stream()
                .map(ticket -> new TicketItem(
                        ticket.getId(),
                        ticket.getTicketIndex(),
                        ticket.getHolderName(),
                        maskCpf(ticket.getHolderCpf()),
                        ticket.getCategory().name(),
                        ticket.getIssuanceMode().name(),
                        ticket.getStatus().name(),
                        ticket.getCheckedInAt(),
                        ticket.getCheckedInBy() == null ? null
                                : operatorNames.get(ticket.getCheckedInBy()),
                        ticket.getAccessToken() == null ? null
                                : "/ingresso/" + ticket.getAccessToken()))
                .toList();

        String next = to < filtered.size() ? encodeCursor(to) : null;
        return new TicketList(items, next);
    }

    public CancelResult cancelTicket(UUID eventId, UUID ticketId, String reason) {
        tenantGuard.requireEvent(eventId);
        Ticket ticket = ticketRepository.findByIdAndEventId(ticketId, eventId)
                .orElseThrow(DomainException::ticketNotFound);
        if (ticket.getStatus() == TicketStatus.CHECKED_IN) {
            throw DomainException.invalidState("Não é possível cancelar um ingresso já utilizado.");
        }
        if (ticket.getStatus() != TicketStatus.CANCELLED) {
            ticket.setStatus(TicketStatus.CANCELLED);
            ticket.setCancelledAt(Instant.now());
            ticket.setCancelReason(trimToNull(reason));
            ticketRepository.save(ticket);
        }
        return new CancelResult(ticket.getId(), ticket.getStatus().name());
    }

    public EmailResend resendTicket(UUID eventId, UUID ticketId, String toEmail) {
        tenantGuard.requireEvent(eventId);
        Ticket ticket = ticketRepository.findByIdAndEventId(ticketId, eventId)
                .orElseThrow(DomainException::ticketNotFound);
        if (ticket.getIssuanceMode() != IssuanceMode.QR || ticket.getAccessToken() == null) {
            throw DomainException.invalidState(
                    "Este ingresso é apenas de lista e não possui e-mail/QR para reenvio.");
        }
        String override = trimToNull(toEmail);
        if (override == null && (ticket.getHolderEmail() == null || ticket.getHolderEmail().isBlank())) {
            throw DomainException.invalidState("Ingresso sem e-mail cadastrado; informe toEmail.");
        }
        transactionalEmailService.scheduleCourtesyEmail(ticketId, override);
        return new EmailResend("NOT_SENT");
    }

    public AlertList listAlerts(UUID eventId, String status) {
        tenantGuard.requireEvent(eventId);
        boolean onlyOpen = status == null || status.isBlank() || "open".equalsIgnoreCase(status);
        List<CheckInAttempt> attempts = checkInAttemptRepository
                .findByEventIdAndResultInOrderByReceivedAtDesc(eventId, CONFLICT_RESULTS).stream()
                .filter(attempt -> !onlyOpen || attempt.getAcknowledgedAt() == null)
                .toList();

        Set<UUID> userIds = attempts.stream()
                .map(CheckInAttempt::getOperatorUserId)
                .collect(Collectors.toSet());
        Map<UUID, String> operatorNames = operatorNames(userIds);

        Set<UUID> ticketIds = attempts.stream()
                .map(CheckInAttempt::getTicketId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, Ticket> ticketsById = ticketRepository.findAllById(ticketIds).stream()
                .collect(Collectors.toMap(Ticket::getId, Function.identity()));
        Set<UUID> firstOperatorIds = ticketsById.values().stream()
                .map(Ticket::getCheckedInBy)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> firstOperatorNames = operatorNames(firstOperatorIds);

        List<AlertItem> items = new ArrayList<>(attempts.size());
        for (CheckInAttempt attempt : attempts) {
            Ticket ticket = attempt.getTicketId() == null ? null
                    : ticketsById.get(attempt.getTicketId());
            FirstCheckIn firstCheckIn = null;
            if (ticket != null && ticket.getCheckedInAt() != null) {
                firstCheckIn = new FirstCheckIn(ticket.getCheckedInAt(),
                        ticket.getCheckedInBy() == null ? null
                                : firstOperatorNames.get(ticket.getCheckedInBy()),
                        ticket.getCheckedInDevice());
            }
            items.add(new AlertItem(
                    attempt.getId(),
                    attempt.getResult().name(),
                    attempt.getTicketId(),
                    ticket == null ? null : ticket.getHolderName(),
                    attempt.getDeviceId(),
                    operatorNames.get(attempt.getOperatorUserId()),
                    attempt.getScannedAt(),
                    firstCheckIn,
                    attempt.getAcknowledgedAt()));
        }
        return new AlertList(items);
    }

    @Transactional
    public AlertAck acknowledgeAlert(UUID eventId, Long alertId, UUID userId) {
        tenantGuard.requireEvent(eventId);
        CheckInAttempt attempt = checkInAttemptRepository.findByIdAndEventId(alertId, eventId)
                .orElseThrow(() -> new DomainException(DomainErrorCode.ALERT_NOT_FOUND));
        if (attempt.getAcknowledgedAt() == null) {
            attempt.setAcknowledgedAt(Instant.now());
            attempt.setAcknowledgedBy(userId);
            checkInAttemptRepository.save(attempt);
        }
        return new AlertAck(attempt.getId(), attempt.getAcknowledgedAt());
    }

    private Map<UUID, String> operatorNames(Set<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> names = new HashMap<>();
        for (User user : userRepository.findAllById(ids)) {
            names.put(user.getId(), user.getDisplayName());
        }
        return names;
    }

    private boolean matchesOrder(Order order, String needle, String digits) {
        if (needle == null && digits == null) {
            return true;
        }
        if (needle != null) {
            if (order.getBuyerName() != null
                    && order.getBuyerName().toLowerCase().contains(needle)) {
                return true;
            }
            if (order.getBuyerEmail() != null
                    && order.getBuyerEmail().toLowerCase().contains(needle)) {
                return true;
            }
        }
        return digits != null && order.getBuyerCpf() != null && order.getBuyerCpf().contains(digits);
    }

    private boolean matchesTicket(Ticket ticket, String needle, String digits) {
        if (needle == null && digits == null) {
            return true;
        }
        if (needle != null && ticket.getHolderName() != null
                && ticket.getHolderName().toLowerCase().contains(needle)) {
            return true;
        }
        return digits != null && ticket.getHolderCpf() != null
                && ticket.getHolderCpf().contains(digits);
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private int decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (decoded.startsWith("offset:")) {
                return Math.max(0, Integer.parseInt(decoded.substring("offset:".length())));
            }
        } catch (RuntimeException ignored) {
            // fall through to first page
        }
        return 0;
    }

    private String encodeCursor(int offset) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("offset:" + offset).getBytes(StandardCharsets.UTF_8));
    }

    private String normalizeSearch(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase();
    }

    private String digitsOnly(String value) {
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("\\D", "");
        return digits.isEmpty() ? null : digits;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    static String maskCpf(String cpf) {
        if (cpf == null || cpf.length() != 11) {
            return null;
        }
        return "***." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-**";
    }

    public record OrderList(List<OrderItem> items, String nextCursor) {
    }

    public record OrderItem(
            UUID orderId,
            Instant createdAt,
            String status,
            String buyerName,
            String buyerEmailMasked,
            String buyerCpfMasked,
            int quantity,
            int totalCents,
            String lotName,
            String emailStatus,
            String accessToken) {
    }

    public record TicketList(List<TicketItem> items, String nextCursor) {
    }

    public record TicketItem(
            UUID ticketId,
            Short index,
            String holderName,
            String cpfMasked,
            String category,
            String issuanceMode,
            String status,
            Instant checkedInAt,
            String checkedInByName,
            String magicLink) {
    }

    public record ResolveResult(UUID orderId, String status, int ticketsIssued) {
    }

    public record CancelResult(UUID ticketId, String status) {
    }

    public record EmailResend(String emailStatus) {
    }

    public record AlertList(List<AlertItem> items) {
    }

    public record AlertItem(
            Long id,
            String result,
            UUID ticketId,
            String holderName,
            String deviceId,
            String operatorName,
            Instant scannedAt,
            FirstCheckIn firstCheckIn,
            Instant acknowledgedAt) {
    }

    public record FirstCheckIn(Instant at, String operatorName, String deviceId) {
    }

    public record AlertAck(Long id, Instant acknowledgedAt) {
    }
}
