package br.com.fasttique.checkin.service;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.repository.UserRepository;
import br.com.fasttique.common.tenant.TenantGuard;
import br.com.fasttique.common.util.Mask;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lightweight door snapshot (contracts §7.1). It never exposes raw QR tokens:
 * the PWA hashes the scanned value with SHA-256 and compares it to
 * {@code qrTokenHash}. CPF is masked and LIST_ONLY tickets are included so they
 * can still be located by the manual search.
 */
@Service
public class SnapshotService {

    private final TicketRepository ticketRepository;
    private final UserRepository userRepository;
    private final CheckInTotalsService totalsService;
    private final TenantGuard tenantGuard;

    public SnapshotService(TicketRepository ticketRepository,
                           UserRepository userRepository,
                           CheckInTotalsService totalsService,
                           TenantGuard tenantGuard) {
        this.ticketRepository = ticketRepository;
        this.userRepository = userRepository;
        this.totalsService = totalsService;
        this.tenantGuard = tenantGuard;
    }

    public SnapshotEnvelope build(UUID eventId) {
        tenantGuard.requireEvent(eventId);

        List<Ticket> tickets = ticketRepository.findByEventIdOrderByCreatedAtDesc(eventId);
        Map<UUID, String> operatorNames = operatorNames(tickets);
        List<SnapshotTicket> views = tickets.stream()
                .map(ticket -> new SnapshotTicket(
                        ticket.getId(),
                        sha256Hex(ticket.getQrToken()),
                        ticket.getStatus().name(),
                        ticket.getCategory().name(),
                        ticket.getHolderName(),
                        Mask.cpf(ticket.getHolderCpf()),
                        ticket.getCheckedInAt(),
                        ticket.getCheckedInBy() == null ? null : operatorNames.get(ticket.getCheckedInBy())))
                .toList();

        CheckInTotalsService.Totals totals = totalsService.totals(eventId);
        String version = etag(views, totals);
        Snapshot snapshot = new Snapshot(eventId, version, Instant.now(), views, totals);
        return new SnapshotEnvelope(version, snapshot);
    }

    public boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || etag == null) {
            return false;
        }
        return ifNoneMatch.trim().equals(etag.trim());
    }

    private Map<UUID, String> operatorNames(List<Ticket> tickets) {
        Set<UUID> ids = tickets.stream()
                .map(Ticket::getCheckedInBy)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> names = new HashMap<>();
        for (User user : userRepository.findAllById(ids)) {
            names.put(user.getId(), user.getDisplayName());
        }
        return names;
    }

    private String etag(List<SnapshotTicket> tickets, CheckInTotalsService.Totals totals) {
        StringBuilder builder = new StringBuilder();
        for (SnapshotTicket ticket : tickets) {
            builder.append(ticket.id()).append('|')
                    .append(ticket.status()).append('|')
                    .append(ticket.checkedInAt()).append('|')
                    .append(ticket.checkedInByName()).append(';');
        }
        builder.append("totals:")
                .append(totals.checkedInTickets()).append(',')
                .append(totals.doorSales()).append(',')
                .append(totals.totalEntries());
        String hash = sha256Hex(builder.toString());
        return "W/\"" + hash.substring(0, 16) + "\"";
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte current : hash) {
                hex.append(Character.forDigit((current >> 4) & 0xF, 16));
                hex.append(Character.forDigit(current & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }

    public record SnapshotEnvelope(String etag, Snapshot snapshot) {
    }

    public record Snapshot(
            UUID eventId,
            String version,
            Instant generatedAt,
            List<SnapshotTicket> tickets,
            CheckInTotalsService.Totals totals) {
    }

    public record SnapshotTicket(
            UUID id,
            String qrTokenHash,
            String status,
            String category,
            String holderName,
            String cpfMasked,
            Instant checkedInAt,
            String checkedInByName) {
    }
}
