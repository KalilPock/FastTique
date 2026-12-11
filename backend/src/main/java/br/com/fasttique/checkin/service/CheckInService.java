package br.com.fasttique.checkin.service;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.repository.UserRepository;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.checkin.domain.CheckInAttempt;
import br.com.fasttique.checkin.domain.CheckInResult;
import br.com.fasttique.checkin.domain.CheckInSource;
import br.com.fasttique.checkin.repository.CheckInAttemptRepository;
import br.com.fasttique.common.tenant.TenantGuard;
import br.com.fasttique.common.util.Mask;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Door check-in (contracts §7.2–7.4). The atomic {@code UPDATE ... WHERE
 * status = 'VALID'} decides the winner between two devices reading the same QR;
 * the loser is classified as {@code ALREADY_USED} and receives the first
 * check-in timestamp/operator. Every attempt is audited in
 * {@code checkin_attempts}.
 */
@Service
public class CheckInService {

    private final TicketRepository ticketRepository;
    private final CheckInAttemptRepository checkInAttemptRepository;
    private final CheckInAttemptRecorder attemptRecorder;
    private final UserRepository userRepository;
    private final TenantGuard tenantGuard;

    public CheckInService(TicketRepository ticketRepository,
                          CheckInAttemptRepository checkInAttemptRepository,
                          CheckInAttemptRecorder attemptRecorder,
                          UserRepository userRepository,
                          TenantGuard tenantGuard) {
        this.ticketRepository = ticketRepository;
        this.checkInAttemptRepository = checkInAttemptRepository;
        this.attemptRecorder = attemptRecorder;
        this.userRepository = userRepository;
        this.tenantGuard = tenantGuard;
    }

    @Transactional
    public ScanOutcome scan(UUID eventId, UUID operatorUserId, String deviceId, UUID clientEventId, String qrToken) {
        return process(eventId, operatorUserId, deviceId, clientEventId, qrToken, null, CheckInSource.ONLINE_SCAN);
    }

    @Transactional
    public ScanOutcome manualCheckIn(UUID eventId, UUID operatorUserId, String deviceId, UUID clientEventId, UUID ticketId) {
        return process(eventId, operatorUserId, deviceId, clientEventId, null, ticketId, CheckInSource.MANUAL_SEARCH);
    }

    public List<SearchItem> search(UUID eventId, String query) {
        tenantGuard.requireEvent(eventId);
        if (query == null) {
            return List.of();
        }
        String term = query.trim();
        if (term.length() < 3) {
            return List.of();
        }

        String digits = term.replaceAll("\\D", "");
        boolean byCpf = digits.length() >= 3 && term.matches("[0-9.\\-\\s]+");
        String normalized = normalize(term);

        List<Ticket> matches = ticketRepository.findByEventIdOrderByCreatedAtDesc(eventId).stream()
                .filter(ticket -> byCpf
                        ? ticket.getHolderCpf() != null && ticket.getHolderCpf().contains(digits)
                        : ticket.getHolderName() != null && normalize(ticket.getHolderName()).contains(normalized))
                .limit(20)
                .toList();

        Map<UUID, String> operatorNames = operatorNames(matches);
        return matches.stream()
                .map(ticket -> new SearchItem(
                        ticket.getId(),
                        ticket.getHolderName(),
                        Mask.cpf(ticket.getHolderCpf()),
                        ticket.getCategory().name(),
                        ticket.getIssuanceMode().name(),
                        ticket.getStatus().name(),
                        ticket.getCheckedInAt(),
                        ticket.getCheckedInBy() == null ? null : operatorNames.get(ticket.getCheckedInBy())))
                .toList();
    }

    private ScanOutcome process(UUID eventId, UUID operatorUserId, String deviceId, UUID clientEventId,
                                String qrToken, UUID ticketId, CheckInSource source) {
        Event event = tenantGuard.requireEvent(eventId);

        Optional<CheckInAttempt> replay = checkInAttemptRepository
                .findByDeviceIdAndClientEventId(deviceId, clientEventId);
        if (replay.isPresent()) {
            return replayOutcome(eventId, replay.get());
        }

        Instant now = Instant.now();
        int updated = qrToken != null
                ? ticketRepository.checkInByQrToken(eventId, qrToken, operatorUserId, deviceId, source, now,
                        TicketStatus.VALID, TicketStatus.CHECKED_IN)
                : ticketRepository.checkInById(eventId, ticketId, operatorUserId, deviceId, source, now,
                        TicketStatus.VALID, TicketStatus.CHECKED_IN);

        Optional<Ticket> located = locate(eventId, qrToken, ticketId);
        if (updated == 1) {
            Ticket ticket = located.orElse(null);
            return recordOrReplay(event.getOrganizationId(), eventId, ticket, null, operatorUserId, deviceId,
                    clientEventId, source, CheckInResult.ADMITTED, now,
                    new ScanOutcome(CheckInResult.ADMITTED.name(), view(ticket), null, false));
        }

        if (located.isEmpty()) {
            return recordOrReplay(event.getOrganizationId(), eventId, null, qrToken, operatorUserId, deviceId,
                    clientEventId, source, CheckInResult.NOT_FOUND, now,
                    new ScanOutcome(CheckInResult.NOT_FOUND.name(), null, null, false));
        }

        Ticket ticket = located.get();
        if (ticket.getStatus() == TicketStatus.CHECKED_IN) {
            FirstCheckIn first = firstCheckIn(ticket);
            return recordOrReplay(event.getOrganizationId(), eventId, ticket, null, operatorUserId, deviceId,
                    clientEventId, source, CheckInResult.ALREADY_USED, now,
                    new ScanOutcome(CheckInResult.ALREADY_USED.name(), view(ticket), first, false));
        }

        if (ticket.getStatus() == TicketStatus.CANCELLED) {
            return recordOrReplay(event.getOrganizationId(), eventId, ticket, null, operatorUserId, deviceId,
                    clientEventId, source, CheckInResult.CANCELLED, now,
                    new ScanOutcome(CheckInResult.CANCELLED.name(), view(ticket), null, false));
        }

        return recordOrReplay(event.getOrganizationId(), eventId, ticket, null, operatorUserId, deviceId,
                clientEventId, source, CheckInResult.NOT_FOUND, now,
                new ScanOutcome(CheckInResult.NOT_FOUND.name(), view(ticket), null, false));
    }

    private ScanOutcome recordOrReplay(UUID organizationId, UUID eventId, Ticket ticket, String qrTokenPresented,
                                       UUID operatorUserId, String deviceId, UUID clientEventId,
                                       CheckInSource source, CheckInResult result, Instant scannedAt,
                                       ScanOutcome computedOutcome) {
        CheckInAttemptRecorder.RecordedAttempt recorded = attemptRecorder.record(organizationId, eventId,
                ticket == null ? null : ticket.getId(), qrTokenPresented, operatorUserId, deviceId,
                clientEventId, source, result, false, scannedAt);
        if (!recorded.inserted()) {
            return replayOutcome(eventId, recorded.attempt());
        }
        return computedOutcome;
    }

    private ScanOutcome replayOutcome(UUID eventId, CheckInAttempt attempt) {
        Ticket ticket = attempt.getTicketId() == null ? null
                : ticketRepository.findByIdAndEventId(attempt.getTicketId(), eventId).orElse(null);
        FirstCheckIn first = attempt.getResult() == CheckInResult.ALREADY_USED
                ? firstCheckIn(ticket) : null;
        return new ScanOutcome(attempt.getResult().name(), view(ticket), first, true);
    }

    private Optional<Ticket> locate(UUID eventId, String qrToken, UUID ticketId) {
        if (ticketId != null) {
            return ticketRepository.findByIdAndEventId(ticketId, eventId);
        }
        return ticketRepository.findByEventIdAndQrToken(eventId, qrToken);
    }

    private FirstCheckIn firstCheckIn(Ticket ticket) {
        if (ticket == null || ticket.getCheckedInAt() == null) {
            return null;
        }
        String operatorName = ticket.getCheckedInBy() == null ? null
                : userRepository.findById(ticket.getCheckedInBy()).map(User::getDisplayName).orElse(null);
        return new FirstCheckIn(ticket.getCheckedInAt(), operatorName, ticket.getCheckedInDevice());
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

    private TicketView view(Ticket ticket) {
        if (ticket == null) {
            return null;
        }
        return new TicketView(ticket.getId(), ticket.getHolderName(),
                ticket.getCategory().name(), ticket.getTicketIndex());
    }

    private String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }

    public record TicketView(UUID id, String holderName, String category, Short index) {
    }

    public record FirstCheckIn(Instant at, String operatorName, String deviceId) {
    }

    public record ScanOutcome(String result, TicketView ticket, FirstCheckIn firstCheckIn, boolean replayed) {
    }

    public record SearchItem(
            UUID ticketId,
            String holderName,
            String cpfMasked,
            String category,
            String issuanceMode,
            String status,
            Instant checkedInAt,
            String checkedInByName) {
    }
}
