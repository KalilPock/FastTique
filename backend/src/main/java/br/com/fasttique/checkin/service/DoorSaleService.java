package br.com.fasttique.checkin.service;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.checkin.domain.DoorSaleEntry;
import br.com.fasttique.checkin.repository.DoorSaleEntryRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * "Venda na Porta" counter (contracts §7.5). The event row is locked before a
 * decrement so the consolidated total can never go negative; replays by
 * {@code (deviceId, clientEventId)} return the original result.
 */
@Service
public class DoorSaleService {

    private final EventRepository eventRepository;
    private final DoorSaleEntryRepository doorSaleEntryRepository;
    private final CheckInTotalsService totalsService;
    private final TenantGuard tenantGuard;

    public DoorSaleService(EventRepository eventRepository,
                           DoorSaleEntryRepository doorSaleEntryRepository,
                           CheckInTotalsService totalsService,
                           TenantGuard tenantGuard) {
        this.eventRepository = eventRepository;
        this.doorSaleEntryRepository = doorSaleEntryRepository;
        this.totalsService = totalsService;
        this.tenantGuard = tenantGuard;
    }

    @Transactional
    public DoorSaleOutcome apply(UUID eventId, UUID operatorUserId, String deviceId,
                                 UUID clientEventId, int delta, Instant occurredAt) {
        if (delta != 1 && delta != -1) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "A movimentação de venda na porta deve ser +1 ou -1.");
        }

        Event event = tenantGuard.requireEvent(eventId);

        Optional<DoorSaleEntry> replay = doorSaleEntryRepository
                .findByDeviceIdAndClientEventId(deviceId, clientEventId);
        if (replay.isPresent()) {
            return new DoorSaleOutcome(true, totalsService.totals(eventId), true);
        }

        Event locked = eventRepository.lockById(eventId).orElseThrow(DomainException::eventNotFound);
        if (!locked.getOrganizationId().equals(event.getOrganizationId())) {
            throw DomainException.eventNotFound();
        }

        if (delta == -1 && doorSaleEntryRepository.sumDeltaByEventId(eventId) <= 0) {
            throw new DomainException(DomainErrorCode.DOOR_COUNT_BELOW_ZERO,
                    "O contador de venda na porta já está em zero.");
        }

        DoorSaleEntry entry = new DoorSaleEntry();
        entry.setOrganizationId(locked.getOrganizationId());
        entry.setEventId(eventId);
        entry.setOperatorUserId(operatorUserId);
        entry.setDeviceId(deviceId);
        entry.setDelta((short) delta);
        entry.setClientEventId(clientEventId);
        entry.setOccurredAt(clamp(occurredAt));
        doorSaleEntryRepository.save(entry);

        return new DoorSaleOutcome(true, totalsService.totals(eventId), false);
    }

    private Instant clamp(Instant occurredAt) {
        Instant now = Instant.now();
        if (occurredAt == null || occurredAt.isAfter(now)) {
            return now;
        }
        return occurredAt;
    }

    public record DoorSaleOutcome(boolean applied, CheckInTotalsService.Totals totals, boolean replayed) {
    }
}
