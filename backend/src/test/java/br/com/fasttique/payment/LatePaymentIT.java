package br.com.fasttique.payment;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.webhook.WebhookLog;
import br.com.fasttique.payment.webhook.WebhookLogRepository;
import br.com.fasttique.payment.webhook.WebhookOutcome;
import br.com.fasttique.payment.webhook.WebhookProcessingStatus;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.OrderExpirationService;
import br.com.fasttique.support.PaymentTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T067: a Pix confirmed after reservation expiry moves the order to
 * {@code PAID_LATE}, never re-reserves stock and goes to manual review.
 */
class LatePaymentIT extends PaymentTestSupport {

    @Autowired
    private OrderExpirationService expirationService;

    @Autowired
    private WebhookLogRepository webhookLogs;

    @Test
    void paymentAfterExpirationBecomesPaidLateWithNoStockOrTickets() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote", (short) 1, 5000, 2, 2, null);
        Order order = checkoutOrder(event, 2);
        String paymentId = order.getGatewayPaymentId();
        assertEquals(0, lots.findById(lot.getId()).orElseThrow().getAvailableStock());

        order.setExpiresAt(Instant.now().minus(1, ChronoUnit.SECONDS));
        orders.saveAndFlush(order);
        assertTrue(expirationService.expire(order.getId()));
        assertEquals(2, lots.findById(lot.getId()).orElseThrow().getAvailableStock());

        WebhookOutcome outcome = approveAndDeliver(order);

        assertEquals(WebhookOutcome.MANUAL_REVIEW, outcome);
        Order late = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID_LATE, late.getStatus());
        assertEquals(0, tickets.countByOrderId(order.getId()));
        assertEquals(2, lots.findById(lot.getId()).orElseThrow().getAvailableStock());

        List<WebhookLog> logs = webhookLogs.findByProviderAndExternalId(
                GatewayProvider.MERCADO_PAGO, paymentId);
        assertEquals(1, logs.size());
        assertEquals(WebhookProcessingStatus.MANUAL_REVIEW, logs.get(0).getProcessingStatus());
    }
}
