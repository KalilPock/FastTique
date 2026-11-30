package br.com.fasttique.checkin;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.checkin.domain.CheckInAttempt;
import br.com.fasttique.checkin.domain.CheckInResult;
import br.com.fasttique.checkin.repository.CheckInAttemptRepository;
import br.com.fasttique.checkin.service.CheckInService;
import br.com.fasttique.checkin.service.OfflineSyncService;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantContext;
import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.support.PostgresSpringSupport;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T107: offline batch replay is idempotent by {@code (deviceId, clientEventId)},
 * clamps device time to {@code now()} and records {@code CONFLICT_*} attempts with
 * {@code locallyValidated = true}.
 */
class OfflineSyncIT extends PostgresSpringSupport {

    @Autowired
    private OfflineSyncService offlineSyncService;

    @Autowired
    private CheckInService checkInService;

    @Autowired
    private CheckInAttemptRepository checkInAttemptRepository;

    @Autowired
    private TenantContext tenantContext;

    @AfterEach
    void clearTenant() {
        tenantContext.clear();
    }

    @Test
    void appliesCheckinAndReplaysIdempotently() {
        Fixture fixture = fixture();
        Ticket ticket = newTicket(fixture.event(), "Maria da Silva", "12345678909",
                TicketCategory.COURTESY, IssuanceMode.QR, TokenGenerator.newUuid());
        UUID clientEventId = UUID.randomUUID();

        OfflineSyncService.SyncOutcome first = offlineSyncService.sync(
                fixture.event().getId(), fixture.operator().getId(), "portaria-2",
                List.of(new OfflineSyncService.SyncItem("CHECKIN", clientEventId, ticket.getQrToken(),
                        null, null, Instant.now().plus(1, ChronoUnit.HOURS), true)));

        assertEquals(1, first.results().size());
        assertEquals("APPLIED", first.results().get(0).outcome());
        assertEquals(0, first.conflicts());
        assertEquals(1, first.totals().checkedInTickets());

        Ticket stored = tickets.findById(ticket.getId()).orElseThrow();
        assertEquals(TicketStatus.CHECKED_IN, stored.getStatus());
        assertFalse(stored.getCheckedInAt().isAfter(Instant.now()));

        OfflineSyncService.SyncOutcome replay = offlineSyncService.sync(
                fixture.event().getId(), fixture.operator().getId(), "portaria-2",
                List.of(new OfflineSyncService.SyncItem("CHECKIN", clientEventId, ticket.getQrToken(),
                        null, null, Instant.now(), true)));

        assertEquals("REPLAYED", replay.results().get(0).outcome());
        assertEquals(1, replay.totals().checkedInTickets());
    }

    @Test
    void duplicateOfflineCheckinBecomesConflict() {
        Fixture fixture = fixture();
        Ticket ticket = newTicket(fixture.event(), "João Baterista", null,
                TicketCategory.ARTIST, IssuanceMode.QR, TokenGenerator.newUuid());

        checkInService.scan(fixture.event().getId(), fixture.operator().getId(), "portaria-1",
                UUID.randomUUID(), ticket.getQrToken());

        UUID clientEventId = UUID.randomUUID();
        OfflineSyncService.SyncOutcome outcome = offlineSyncService.sync(
                fixture.event().getId(), fixture.operator().getId(), "portaria-2",
                List.of(new OfflineSyncService.SyncItem("CHECKIN", clientEventId, ticket.getQrToken(),
                        null, null, Instant.now(), true)));

        OfflineSyncService.SyncItemResult result = outcome.results().get(0);
        assertEquals("CONFLICT_DUPLICATE", result.outcome());
        assertNotNull(result.firstCheckIn());
        assertNotNull(result.alertId());
        assertEquals(1, outcome.conflicts());

        CheckInAttempt attempt = checkInAttemptRepository
                .findByDeviceIdAndClientEventId("portaria-2", clientEventId).orElseThrow();
        assertEquals(CheckInResult.CONFLICT_DUPLICATE, attempt.getResult());
        assertTrue(attempt.isLocallyValidated());
    }

    @Test
    void unknownTokenBecomesConflict() {
        Fixture fixture = fixture();
        UUID clientEventId = UUID.randomUUID();

        OfflineSyncService.SyncOutcome outcome = offlineSyncService.sync(
                fixture.event().getId(), fixture.operator().getId(), "portaria-2",
                List.of(new OfflineSyncService.SyncItem("CHECKIN", clientEventId,
                        TokenGenerator.newUuid(), null, null, Instant.now(), true)));

        assertEquals("CONFLICT_UNKNOWN_TOKEN", outcome.results().get(0).outcome());
        assertEquals(1, outcome.conflicts());

        CheckInAttempt attempt = checkInAttemptRepository
                .findByDeviceIdAndClientEventId("portaria-2", clientEventId).orElseThrow();
        assertEquals(CheckInResult.CONFLICT_UNKNOWN_TOKEN, attempt.getResult());
        assertTrue(attempt.isLocallyValidated());
    }

    @Test
    void doorSaleItemIsApplied() {
        Fixture fixture = fixture();
        UUID clientEventId = UUID.randomUUID();

        OfflineSyncService.SyncOutcome outcome = offlineSyncService.sync(
                fixture.event().getId(), fixture.operator().getId(), "portaria-2",
                List.of(new OfflineSyncService.SyncItem("DOOR_SALE", clientEventId,
                        null, null, 1, Instant.now(), false)));

        assertEquals("APPLIED", outcome.results().get(0).outcome());
        assertEquals(1, outcome.totals().doorSales());
        assertEquals(1, outcome.totals().totalEntries());
    }

    @Test
    void rejectsBatchesAbove200Items() {
        Fixture fixture = fixture();
        List<OfflineSyncService.SyncItem> items = new ArrayList<>();
        for (int index = 0; index < 201; index++) {
            items.add(new OfflineSyncService.SyncItem("CHECKIN", UUID.randomUUID(),
                    TokenGenerator.newUuid(), null, null, Instant.now(), true));
        }

        DomainException exception = assertThrows(DomainException.class,
                () -> offlineSyncService.sync(fixture.event().getId(), fixture.operator().getId(),
                        "portaria-2", items));
        assertEquals(DomainErrorCode.VALIDATION_ERROR, exception.code());
    }

    private Fixture fixture() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        User operator = newUser(organization, "Maria (Portaria 1)", UserRole.DOOR_OPERATOR);
        return new Fixture(event, operator);
    }

    private record Fixture(Event event, User operator) {
    }
}
