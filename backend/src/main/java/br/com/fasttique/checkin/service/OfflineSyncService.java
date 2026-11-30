package br.com.fasttique.checkin.service;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.repository.UserRepository;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.checkin.domain.CheckInAttempt;
import br.com.fasttique.checkin.domain.CheckInResult;
import br.com.fasttique.checkin.domain.CheckInSource;
import br.com.fasttique.checkin.domain.DoorSaleEntry;
import br.com.fasttique.checkin.repository.CheckInAttemptRepository;
import br.com.fasttique.checkin.repository.DoorSaleEntryRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantGuard;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Offline queue replay (contracts §7.7). Items are processed in {@code scannedAt}
 * order and are idempotent by {@code (deviceId, clientEventId)}. A locally
 * released ticket that the server already used/cancelled/does not know becomes a
 * {@code CONFLICT_*} attempt with {@code locallyValidated = true} and an alert for
 * the organizer; the server never reverses the admission.
 */
@Service
public class OfflineSyncService {

    private static final int MAX_BATCH = 200;

    private final TicketRepository ticketRepository;
    private final CheckInAttemptRepository checkInAttemptRepository;
    private final DoorSaleEntryRepository doorSaleEntryRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final CheckInTotalsService totalsService;
    private final TenantGuard tenantGuard;

    public OfflineSyncService(TicketRepository ticketRepository,
                              CheckInAttemptRepository checkInAttemptRepository,
                              DoorSaleEntryRepository doorSaleEntryRepository,
                              EventRepository eventRepository,
                              UserRepository userRepository,
                              CheckInTotalsService totalsService,
                              TenantGuard tenantGuard) {
        this.ticketRepository = ticketRepository;
        this.checkInAttemptRepository = checkInAttemptRepository;
        this.doorSaleEntryRepository = doorSaleEntryRepository;
        this.eventRepository = eventRepository;
        this.userRepository = userRepository;
        this.totalsService = totalsService;
        this.tenantGuard = tenantGuard;
    }

    @Transactional
    public SyncOutcome sync(UUID eventId, UUID operatorUserId, String deviceId, List<SyncItem> items) {
        Event event = tenantGuard.requireEvent(eventId);
        if (items == null || items.isEmpty()) {
            return new SyncOutcome(List.of(), 0, totalsService.totals(eventId));
        }
        if (items.size() > MAX_BATCH) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Lote de sincronização excede 200 itens.");
        }

        List<SyncItem> ordered = new ArrayList<>(items);
        ordered.sort(Comparator.comparing(item -> item.scannedAt() == null ? Instant.EPOCH : item.scannedAt()));

        List<SyncItemResult> results = new ArrayList<>(ordered.size());
        int conflicts = 0;
        for (SyncItem item : ordered) {
            SyncItemResult result = process(event, operatorUserId, deviceId, item);
            if (result.outcome().startsWith("CONFLICT_")) {
                conflicts++;
            }
            results.add(result);
        }
        return new SyncOutcome(results, conflicts, totalsService.totals(eventId));
    }

    private SyncItemResult process(Event event, UUID operatorUserId, String deviceId, SyncItem item) {
        if (item == null || item.clientEventId() == null) {
            return new SyncItemResult(item == null ? null : item.clientEventId(),
                    "REJECTED_INVALID", null, null);
        }
        String type = item.type() == null ? "" : item.type().trim().toUpperCase();
        return switch (type) {
            case "CHECKIN" -> processCheckin(event, operatorUserId, deviceId, item, false);
            case "CHECKIN_MANUAL" -> processCheckin(event, operatorUserId, deviceId, item, true);
            case "DOOR_SALE" -> processDoorSale(event, operatorUserId, deviceId, item);
            default -> new SyncItemResult(item.clientEventId(), "REJECTED_INVALID", null, null);
        };
    }

    private SyncItemResult processCheckin(Event event, UUID operatorUserId, String deviceId,
                                          SyncItem item, boolean manual) {
        Optional<CheckInAttempt> replay = checkInAttemptRepository
                .findByDeviceIdAndClientEventId(deviceId, item.clientEventId());
        if (replay.isPresent()) {
            return new SyncItemResult(item.clientEventId(), "REPLAYED",
                    firstCheckInForAttempt(event.getId(), replay.get()), replay.get().getId());
        }

        Instant scannedAt = clamp(item.scannedAt());
        int updated;
        if (manual) {
            if (item.ticketId() == null) {
                return new SyncItemResult(item.clientEventId(), "REJECTED_INVALID", null, null);
            }
            updated = ticketRepository.checkInById(event.getId(), item.ticketId(), operatorUserId, deviceId,
                    CheckInSource.OFFLINE_SYNC, scannedAt, TicketStatus.VALID, TicketStatus.CHECKED_IN);
        } else {
            if (item.qrToken() == null || item.qrToken().isBlank()) {
                return new SyncItemResult(item.clientEventId(), "REJECTED_INVALID", null, null);
            }
            updated = ticketRepository.checkInByQrToken(event.getId(), item.qrToken(), operatorUserId, deviceId,
                    CheckInSource.OFFLINE_SYNC, scannedAt, TicketStatus.VALID, TicketStatus.CHECKED_IN);
        }

        Optional<Ticket> located = locate(event.getId(), item);
        if (updated == 1) {
            CheckInAttempt attempt = record(event.getOrganizationId(), event.getId(), located.orElse(null),
                    null, operatorUserId, deviceId, item.clientEventId(),
                    CheckInSource.OFFLINE_SYNC, CheckInResult.ADMITTED, true, scannedAt);
            return new SyncItemResult(item.clientEventId(), "APPLIED", null, attempt.getId());
        }

        if (located.isEmpty()) {
            CheckInAttempt attempt = record(event.getOrganizationId(), event.getId(), null,
                    item.qrToken(), operatorUserId, deviceId, item.clientEventId(),
                    CheckInSource.OFFLINE_SYNC, CheckInResult.CONFLICT_UNKNOWN_TOKEN, true, scannedAt);
            return new SyncItemResult(item.clientEventId(), "CONFLICT_UNKNOWN_TOKEN", null, attempt.getId());
        }

        Ticket ticket = located.get();
        if (ticket.getStatus() == TicketStatus.CANCELLED) {
            CheckInAttempt attempt = record(event.getOrganizationId(), event.getId(), ticket,
                    null, operatorUserId, deviceId, item.clientEventId(),
                    CheckInSource.OFFLINE_SYNC, CheckInResult.CONFLICT_CANCELLED, true, scannedAt);
            return new SyncItemResult(item.clientEventId(), "CONFLICT_CANCELLED", null, attempt.getId());
        }

        CheckInAttempt attempt = record(event.getOrganizationId(), event.getId(), ticket,
                null, operatorUserId, deviceId, item.clientEventId(),
                CheckInSource.OFFLINE_SYNC, CheckInResult.CONFLICT_DUPLICATE, true, scannedAt);
        return new SyncItemResult(item.clientEventId(), "CONFLICT_DUPLICATE",
                firstCheckIn(ticket), attempt.getId());
    }

    private SyncItemResult processDoorSale(Event event, UUID operatorUserId, String deviceId, SyncItem item) {
        Optional<DoorSaleEntry> replay = doorSaleEntryRepository
                .findByDeviceIdAndClientEventId(deviceId, item.clientEventId());
        if (replay.isPresent()) {
            return new SyncItemResult(item.clientEventId(), "REPLAYED", null, null);
        }

        int delta = item.delta() == null ? 0 : item.delta();
        if (delta != 1 && delta != -1) {
            return new SyncItemResult(item.clientEventId(), "REJECTED_INVALID", null, null);
        }

        eventRepository.lockById(event.getId()).orElseThrow(DomainException::eventNotFound);
        if (delta == -1 && doorSaleEntryRepository.sumDeltaByEventId(event.getId()) <= 0) {
            return new SyncItemResult(item.clientEventId(), "REJECTED_BELOW_ZERO", null, null);
        }

        DoorSaleEntry entry = new DoorSaleEntry();
        entry.setOrganizationId(event.getOrganizationId());
        entry.setEventId(event.getId());
        entry.setOperatorUserId(operatorUserId);
        entry.setDeviceId(deviceId);
        entry.setDelta((short) delta);
        entry.setClientEventId(item.clientEventId());
        entry.setOccurredAt(clamp(item.scannedAt()));
        doorSaleEntryRepository.save(entry);
        return new SyncItemResult(item.clientEventId(), "APPLIED", null, null);
    }

    private Optional<Ticket> locate(UUID eventId, SyncItem item) {
        if (item.ticketId() != null) {
            return ticketRepository.findByIdAndEventId(item.ticketId(), eventId);
        }
        return ticketRepository.findByEventIdAndQrToken(eventId, item.qrToken());
    }

    private CheckInAttempt record(UUID organizationId, UUID eventId, Ticket ticket, String qrTokenPresented,
                                  UUID operatorUserId, String deviceId, UUID clientEventId,
                                  CheckInSource source, CheckInResult result, boolean locallyValidated,
                                  Instant scannedAt) {
        CheckInAttempt attempt = new CheckInAttempt();
        attempt.setOrganizationId(organizationId);
        attempt.setEventId(eventId);
        attempt.setTicketId(ticket == null ? null : ticket.getId());
        attempt.setQrTokenPresented(qrTokenPresented);
        attempt.setOperatorUserId(operatorUserId);
        attempt.setDeviceId(deviceId);
        attempt.setClientEventId(clientEventId);
        attempt.setSource(source);
        attempt.setResult(result);
        attempt.setLocallyValidated(locallyValidated);
        attempt.setScannedAt(scannedAt);
        return checkInAttemptRepository.save(attempt);
    }

    private CheckInService.FirstCheckIn firstCheckInForAttempt(UUID eventId, CheckInAttempt attempt) {
        if (attempt.getTicketId() == null) {
            return null;
        }
        return ticketRepository.findByIdAndEventId(attempt.getTicketId(), eventId)
                .map(this::firstCheckIn)
                .orElse(null);
    }

    private CheckInService.FirstCheckIn firstCheckIn(Ticket ticket) {
        if (ticket == null || ticket.getCheckedInAt() == null) {
            return null;
        }
        String operatorName = ticket.getCheckedInBy() == null ? null
                : userRepository.findById(ticket.getCheckedInBy()).map(User::getDisplayName).orElse(null);
        return new CheckInService.FirstCheckIn(ticket.getCheckedInAt(), operatorName, ticket.getCheckedInDevice());
    }

    private Instant clamp(Instant scannedAt) {
        Instant now = Instant.now();
        if (scannedAt == null || scannedAt.isAfter(now)) {
            return now;
        }
        return scannedAt;
    }

    public record SyncItem(
            String type,
            UUID clientEventId,
            String qrToken,
            UUID ticketId,
            Integer delta,
            Instant scannedAt,
            Boolean locallyValidated) {
    }

    public record SyncItemResult(
            UUID clientEventId,
            String outcome,
            CheckInService.FirstCheckIn firstCheckIn,
            Long alertId) {
    }

    public record SyncOutcome(
            List<SyncItemResult> results,
            int conflicts,
            CheckInTotalsService.Totals totals) {
    }
}
