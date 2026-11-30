package br.com.fasttique.checkin;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.checkin.service.DoorSaleService;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantContext;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.support.PostgresSpringSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T108: door counter accepts +1/-1, never goes below zero, and replays return the
 * original result without double counting.
 */
class DoorSaleIT extends PostgresSpringSupport {

    @Autowired
    private DoorSaleService doorSaleService;

    @Autowired
    private TenantContext tenantContext;

    @AfterEach
    void clearTenant() {
        tenantContext.clear();
    }

    @Test
    void incrementsDecrementsAndRejectsBelowZero() {
        Fixture fixture = fixture();

        DoorSaleService.DoorSaleOutcome increment = doorSaleService.apply(
                fixture.event().getId(), fixture.operator().getId(), "portaria-1",
                UUID.randomUUID(), 1, Instant.now());
        assertTrue(increment.applied());
        assertFalse(increment.replayed());
        assertEquals(1, increment.totals().doorSales());

        DoorSaleService.DoorSaleOutcome decrement = doorSaleService.apply(
                fixture.event().getId(), fixture.operator().getId(), "portaria-1",
                UUID.randomUUID(), -1, Instant.now());
        assertEquals(0, decrement.totals().doorSales());

        DomainException exception = assertThrows(DomainException.class,
                () -> doorSaleService.apply(fixture.event().getId(), fixture.operator().getId(),
                        "portaria-1", UUID.randomUUID(), -1, Instant.now()));
        assertEquals(DomainErrorCode.DOOR_COUNT_BELOW_ZERO, exception.code());
    }

    @Test
    void replayReturnsOriginalResult() {
        Fixture fixture = fixture();
        UUID clientEventId = UUID.randomUUID();

        DoorSaleService.DoorSaleOutcome first = doorSaleService.apply(
                fixture.event().getId(), fixture.operator().getId(), "portaria-1",
                clientEventId, 1, Instant.now());
        assertEquals(1, first.totals().doorSales());

        DoorSaleService.DoorSaleOutcome replay = doorSaleService.apply(
                fixture.event().getId(), fixture.operator().getId(), "portaria-1",
                clientEventId, 1, Instant.now());
        assertTrue(replay.replayed());
        assertEquals(1, replay.totals().doorSales());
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
