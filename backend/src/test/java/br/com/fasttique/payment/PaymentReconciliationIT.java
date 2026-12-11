package br.com.fasttique.payment;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.OrderExpirationService;
import br.com.fasttique.sales.service.PaymentReconciliationService;
import br.com.fasttique.support.PaymentTestSupport;
import br.com.fasttique.support.WireMockBrevo;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * P1.7: an approved Pix whose webhook was lost is confirmed by the active
 * reconciliation job; repeated runs are idempotent and a late payment becomes
 * {@code PAID_LATE} without issuing tickets.
 */
class PaymentReconciliationIT extends PaymentTestSupport {

    private static final int ALL_PENDING = 10_000;

    private static final WireMockBrevo BREVO = new WireMockBrevo().start();

    @DynamicPropertySource
    static void brevo(DynamicPropertyRegistry registry) {
        registry.add("app.brevo.base-url", BREVO::baseUrl);
        registry.add("app.brevo.api-key", () -> "test-brevo-key");
    }

    @Autowired
    private PaymentReconciliationService reconciliationService;

    @Autowired
    private OrderExpirationService expirationService;

    @BeforeEach
    void resetBrevo() {
        BREVO.reset();
        BREVO.stubSendEmailAccepted("message-id-1");
    }

    @AfterAll
    static void stopBrevo() {
        BREVO.close();
    }

    @Test
    void recoversApprovedPaymentWithoutWebhookAndIsIdempotent() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        Order order = checkoutOrder(event, 2);
        assertEquals(OrderStatus.PENDING_PAYMENT, order.getStatus());

        mockGateway.approve(order.getGatewayPaymentId());
        reconciliationService.reconcile(0, 86_400, ALL_PENDING);

        Order confirmed = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID, confirmed.getStatus());
        assertEquals(2, tickets.countByOrderId(order.getId()));

        reconciliationService.reconcile(0, 86_400, ALL_PENDING);
        assertEquals(OrderStatus.PAID, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(2, tickets.countByOrderId(order.getId()));
    }

    @Test
    void lateApprovedPaymentBecomesPaidLateWithoutTickets() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote", (short) 1, 5000, 2, 2, null);
        Order order = checkoutOrder(event, 2);

        order.setExpiresAt(Instant.now().minus(1, ChronoUnit.SECONDS));
        orders.saveAndFlush(order);
        expirationService.expire(order.getId());
        mockGateway.approve(order.getGatewayPaymentId());

        reconciliationService.reconcile(0, 86_400, ALL_PENDING);

        Order late = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID_LATE, late.getStatus());
        assertEquals(0, tickets.countByOrderId(order.getId()));
        assertEquals(2, lots.findById(lot.getId()).orElseThrow().getAvailableStock());
    }
}
