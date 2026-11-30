package br.com.fasttique.organizer;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.checkin.domain.CheckInSource;
import br.com.fasttique.checkin.domain.DoorSaleEntry;
import br.com.fasttique.checkin.repository.DoorSaleEntryRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantContext;
import br.com.fasttique.organizer.service.CourtesyService;
import br.com.fasttique.organizer.service.DashboardService;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.support.PaymentTestSupport;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T088: dashboard aggregates revenue (gross/net/fee/gateway fee), lots,
 * courtesies, check-ins, door sales and the consolidated {@code totalEntries}.
 */
class DashboardServiceIT extends PaymentTestSupport {

    @Autowired
    private DashboardService dashboardService;

    @Autowired
    private CourtesyService courtesyService;

    @Autowired
    private DoorSaleEntryRepository doorSaleEntries;

    @Autowired
    private TenantContext tenantContext;

    @AfterEach
    void clearTenant() {
        tenantContext.clear();
    }

    @Test
    void aggregatesRevenueLotsCourtesiesCheckinsAndDoorSales() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "1º Lote", (short) 1, 5000, 10, 10, null);

        Order order = checkoutOrder(event, 2);
        approveAndDeliver(order);
        Order paid = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID, paid.getStatus());

        User operator = newUser(organization, "Maria (Portaria 1)", UserRole.DOOR_OPERATOR);

        Ticket checkedIn = tickets.findByOrderIdOrderByTicketIndexAsc(order.getId()).get(0);
        checkedIn.setStatus(TicketStatus.CHECKED_IN);
        checkedIn.setCheckedInAt(Instant.now());
        checkedIn.setCheckedInBy(operator.getId());
        checkedIn.setCheckedInDevice("portaria-1");
        checkedIn.setCheckinSource(CheckInSource.ONLINE_SCAN);
        tickets.saveAndFlush(checkedIn);

        DoorSaleEntry door = new DoorSaleEntry();
        door.setOrganizationId(organization.getId());
        door.setEventId(event.getId());
        door.setOperatorUserId(operator.getId());
        door.setDeviceId("portaria-1");
        door.setDelta((short) 1);
        door.setClientEventId(UUID.randomUUID());
        door.setOccurredAt(Instant.now());
        doorSaleEntries.saveAndFlush(door);

        courtesyService.issue(event.getId(), new CourtesyService.IssueCommand(
                TicketCategory.ARTIST, IssuanceMode.QR, "Banda X", false,
                List.of(new CourtesyService.Holder("João Baterista", null, "joao@exemplo.com"))),
                operator.getId());
        courtesyService.issue(event.getId(), new CourtesyService.IssueCommand(
                TicketCategory.VIP, IssuanceMode.LIST_ONLY, "Lista VIP", false,
                List.of(new CourtesyService.Holder("Ana Backstage", null, null))),
                operator.getId());

        DashboardService.DashboardEnvelope envelope = dashboardService.build(event.getId());
        DashboardService.DashboardResponse dashboard = envelope.dashboard();

        assertEquals(paid.getTotalChargedCents().longValue(), dashboard.revenue().grossCents());
        assertEquals(paid.getPlatformFeeCents().longValue(), dashboard.revenue().platformFeeCents());
        assertEquals(paid.getGatewayFeeCents().longValue(), dashboard.revenue().gatewayFeeCents());
        assertEquals(paid.getOrganizerNetCents().longValue(), dashboard.revenue().organizerNetCents());
        assertEquals(1, dashboard.revenue().paidOrders());
        assertEquals(0, dashboard.revenue().pendingOrders());

        DashboardService.Lot lot = dashboard.lots().get(0);
        assertEquals(2, lot.sold());
        assertEquals(8, lot.available());
        assertEquals(0, lot.pendingHold());
        assertEquals("ACTIVE", lot.status());

        assertEquals(2, dashboard.courtesies().issued());
        assertEquals(1, dashboard.checkins().total());
        assertEquals(1, dashboard.checkins().paid());
        assertEquals(0, dashboard.checkins().courtesy());
        assertEquals(1, dashboard.door().sales());
        assertEquals(2, dashboard.totalEntries());
        assertEquals(0, dashboard.alerts().openConflicts());

        assertTrue(dashboardService.matches(envelope.etag(), envelope.etag()));
        assertFalse(dashboardService.matches("\"outro-etag\"", envelope.etag()));
    }

    @Test
    void etagIsStableWhenNothingChanges() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);

        DashboardService.DashboardEnvelope first = dashboardService.build(event.getId());
        DashboardService.DashboardEnvelope second = dashboardService.build(event.getId());

        assertEquals(first.etag(), second.etag());
        assertTrue(dashboardService.matches(first.etag(), second.etag()));
    }

    @Test
    void rejectsForeignTenantWithNotFound() {
        Organization owner = newOrganization(GatewayProvider.MERCADO_PAGO);
        Organization other = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(owner, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);

        tenantContext.setOrganizationId(other.getId());

        DomainException exception = assertThrows(DomainException.class,
                () -> dashboardService.build(event.getId()));
        assertEquals(DomainErrorCode.EVENT_NOT_FOUND, exception.code());
    }
}
