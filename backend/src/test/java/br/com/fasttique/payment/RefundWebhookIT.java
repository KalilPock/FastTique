package br.com.fasttique.payment;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.ops.ErrorAlertNotifier;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.webhook.WebhookOutcome;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.support.Fixtures;
import br.com.fasttique.support.PaymentTestSupport;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * T072: {@code refunded|charged_back} moves a paid order to {@code REFUNDED},
 * cancels VALID tickets and raises an alert when a ticket was already used.
 */
class RefundWebhookIT extends PaymentTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private ErrorAlertNotifier alertNotifier;

    @Test
    void refundCancelsValidTicketsAndAlertsWhenCheckedIn() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        Order order = checkoutOrder(event, 2);

        assertEquals(WebhookOutcome.PROCESSED, approveAndDeliver(order));
        assertEquals(OrderStatus.PAID, orders.findById(order.getId()).orElseThrow().getStatus());

        List<Ticket> issued = tickets.findByOrderIdOrderByTicketIndexAsc(order.getId());
        assertEquals(2, issued.size());
        checkIn(organization, issued.get(0));

        mockGateway.refund(order.getGatewayPaymentId());
        WebhookOutcome outcome = deliverWebhook(order.getGatewayPaymentId());

        assertEquals(WebhookOutcome.PROCESSED, outcome);
        assertEquals(OrderStatus.REFUNDED, orders.findById(order.getId()).orElseThrow().getStatus());

        List<Ticket> afterRefund = tickets.findByOrderIdOrderByTicketIndexAsc(order.getId());
        Ticket checkedIn = afterRefund.stream()
                .filter(ticket -> ticket.getId().equals(issued.get(0).getId()))
                .findFirst().orElseThrow();
        Ticket cancelled = afterRefund.stream()
                .filter(ticket -> ticket.getId().equals(issued.get(1).getId()))
                .findFirst().orElseThrow();

        assertEquals(TicketStatus.CHECKED_IN, checkedIn.getStatus());
        assertEquals(TicketStatus.CANCELLED, cancelled.getStatus());
        verify(alertNotifier, atLeastOnce()).notifyError(eq("refund-checked-in"), anyString());
    }

    private void checkIn(Organization organization, Ticket ticket) {
        UUID operatorId = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, organization_id, email, password_hash, display_name, role)
                values (?, ?, ?, ?, ?, 'ORGANIZER')
                """, operatorId, organization.getId(), Fixtures.email(), "hash", "Operador");
        jdbc.update("""
                update tickets
                   set status = 'CHECKED_IN', checked_in_at = now(), checked_in_by = ?
                 where id = ?
                """, operatorId, ticket.getId());
    }
}
