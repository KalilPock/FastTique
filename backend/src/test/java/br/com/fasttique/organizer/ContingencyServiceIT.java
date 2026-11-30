package br.com.fasttique.organizer;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.checkin.domain.CheckInSource;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantContext;
import br.com.fasttique.organizer.service.ContingencyService;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.OrderExpirationService;
import br.com.fasttique.support.PaymentTestSupport;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T090: contingency resends e-mails, resolves {@code PAID_LATE} with
 * {@code ISSUE|MARK_REFUNDED}, blocks {@code ISSUE} without stock and refuses to
 * cancel a ticket that was already used.
 */
class ContingencyServiceIT extends PaymentTestSupport {

    @Autowired
    private ContingencyService contingencyService;

    @Autowired
    private OrderExpirationService expirationService;

    @Autowired
    private TenantContext tenantContext;

    @AfterEach
    void clearTenant() {
        tenantContext.clear();
    }

    @Test
    void resendsPaidOrderEmail() {
        Fixture fixture = paidFixture();

        ContingencyService.EmailResend result = contingencyService.resendOrderEmail(
                fixture.event().getId(), fixture.order().getId(), "outro@exemplo.com");

        assertEquals("NOT_SENT", result.emailStatus());
    }

    @Test
    void issueLatePaymentWhenStockIsAvailable() {
        Fixture fixture = latePaymentFixture();

        ContingencyService.ResolveResult result = contingencyService.resolveLatePayment(
                fixture.event().getId(), fixture.order().getId(), "ISSUE", null);

        assertEquals("PAID", result.status());
        assertEquals(2, result.ticketsIssued());
        assertEquals(OrderStatus.PAID, orders.findById(fixture.order().getId()).orElseThrow().getStatus());
        assertEquals(2, tickets.findByOrderIdOrderByTicketIndexAsc(fixture.order().getId()).size());
        assertEquals(0, lots.findById(fixture.lot().getId()).orElseThrow().getAvailableStock());
    }

    @Test
    void issueLatePaymentFailsWhenStockIsGone() {
        Fixture fixture = latePaymentFixture();
        TicketLot lot = lots.findById(fixture.lot().getId()).orElseThrow();
        lot.setAvailableStock(0);
        lots.saveAndFlush(lot);

        DomainException exception = assertThrows(DomainException.class,
                () -> contingencyService.resolveLatePayment(
                        fixture.event().getId(), fixture.order().getId(), "ISSUE", null));
        assertEquals(DomainErrorCode.STOCK_UNAVAILABLE, exception.code());
    }

    @Test
    void markLatePaymentAsRefunded() {
        Fixture fixture = latePaymentFixture();

        ContingencyService.ResolveResult result = contingencyService.resolveLatePayment(
                fixture.event().getId(), fixture.order().getId(), "MARK_REFUNDED", "Estorno manual");

        assertEquals("REFUNDED", result.status());
        assertEquals(OrderStatus.REFUNDED,
                orders.findById(fixture.order().getId()).orElseThrow().getStatus());
    }

    @Test
    void cannotCancelCheckedInTicket() {
        Fixture fixture = paidFixture();
        User operator = newUser(fixture.organization(), "Portaria", UserRole.DOOR_OPERATOR);
        Ticket ticket = tickets.findByOrderIdOrderByTicketIndexAsc(fixture.order().getId()).get(0);
        ticket.setStatus(TicketStatus.CHECKED_IN);
        ticket.setCheckedInAt(Instant.now());
        ticket.setCheckedInBy(operator.getId());
        ticket.setCheckedInDevice("portaria-1");
        ticket.setCheckinSource(CheckInSource.ONLINE_SCAN);
        tickets.saveAndFlush(ticket);

        DomainException exception = assertThrows(DomainException.class,
                () -> contingencyService.cancelTicket(fixture.event().getId(), ticket.getId(),
                        "Cancelamento solicitado"));
        assertEquals(DomainErrorCode.INVALID_STATE, exception.code());
    }

    @Test
    void rejectsForeignTenantOnEveryQuery() {
        Organization owner = newOrganization(GatewayProvider.MERCADO_PAGO);
        Organization other = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(owner, Instant.now().minus(1, ChronoUnit.HOURS));
        tenantContext.setOrganizationId(other.getId());

        assertEquals(DomainErrorCode.EVENT_NOT_FOUND, assertThrows(DomainException.class,
                () -> contingencyService.listOrders(event.getId(), null, null, null, 50, null)).code());
        assertEquals(DomainErrorCode.EVENT_NOT_FOUND, assertThrows(DomainException.class,
                () -> contingencyService.listTickets(event.getId(), null, null, null, 50, null)).code());
        assertEquals(DomainErrorCode.EVENT_NOT_FOUND, assertThrows(DomainException.class,
                () -> contingencyService.listAlerts(event.getId(), "open")).code());
    }

    private Fixture paidFixture() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        Order order = checkoutOrder(event, 2);
        approveAndDeliver(order);
        return new Fixture(organization, event, lot, orders.findById(order.getId()).orElseThrow());
    }

    private Fixture latePaymentFixture() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote", (short) 1, 5000, 2, 2, null);
        Order order = checkoutOrder(event, 2);

        order.setExpiresAt(Instant.now().minus(1, ChronoUnit.SECONDS));
        orders.saveAndFlush(order);
        expirationService.expire(order.getId());

        approveAndDeliver(order);
        Order late = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID_LATE, late.getStatus());
        return new Fixture(organization, event, lot, late);
    }

    private record Fixture(Organization organization, Event event, TicketLot lot, Order order) {
    }
}
