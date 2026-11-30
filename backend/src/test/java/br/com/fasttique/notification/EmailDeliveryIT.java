package br.com.fasttique.notification;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.EmailStatus;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.CheckoutService;
import br.com.fasttique.sales.web.PublicOrderController;
import br.com.fasttique.support.PostgresSpringSupport;
import br.com.fasttique.support.WireMockBrevo;
import br.com.fasttique.ticketing.service.TicketIssuanceService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T070: Brevo delivery retries three times, records the failure on the order and
 * never blocks the Magic Link.
 */
class EmailDeliveryIT extends PostgresSpringSupport {

    private static final WireMockBrevo BREVO = new WireMockBrevo().start();

    @DynamicPropertySource
    static void brevo(DynamicPropertyRegistry registry) {
        registry.add("app.brevo.base-url", BREVO::baseUrl);
        registry.add("app.brevo.api-key", () -> "test-brevo-key");
    }

    @Autowired
    private CheckoutService checkoutService;

    @Autowired
    private TicketIssuanceService ticketIssuanceService;

    @Autowired
    private TransactionalEmailService emailService;

    @Autowired
    private PublicOrderController publicOrderController;

    @BeforeEach
    void resetBrevo() {
        BREVO.reset();
    }

    @AfterAll
    static void stopBrevo() {
        BREVO.close();
    }

    @Test
    void successMarksEmailSent() {
        BREVO.stubSendEmailAccepted("message-id-success");
        Order order = paidOrderWithTickets(2);

        assertTrue(emailService.sendOrderTickets(order.getId()));

        Order sent = orders.findById(order.getId()).orElseThrow();
        assertEquals(EmailStatus.SENT, sent.getEmailStatus());
        assertEquals(1, sent.getEmailAttempts().intValue());
        assertNotNull(sent.getEmailSentAt());
        assertNull(sent.getEmailLastError());
        BREVO.server().verify(1, postRequestedFor(urlEqualTo("/v3/smtp/email")));
    }

    @Test
    void retriesThreeTimesThenRecordsFailureAndMagicLinkStillWorks() {
        BREVO.stubSendEmailFailure(500, "{\"message\":\"temporary outage\"}");
        Order order = paidOrderWithTickets(2);

        assertFalse(emailService.sendOrderTickets(order.getId()));

        Order failed = orders.findById(order.getId()).orElseThrow();
        assertEquals(EmailStatus.FAILED, failed.getEmailStatus());
        assertEquals(3, failed.getEmailAttempts().intValue());
        assertNotNull(failed.getEmailLastError());
        assertNull(failed.getEmailSentAt());
        BREVO.server().verify(3, postRequestedFor(urlEqualTo("/v3/smtp/email")));
        assertEquals(1, emailService.countFailedDeliveries(order.getEventId()));

        ResponseEntity<?> magicLink = publicOrderController.status(order.getAccessToken());
        assertEquals(200, magicLink.getStatusCode().value());
    }

    private Order paidOrderWithTickets(int quantity) {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);

        Order order = checkoutService.checkout(command(event, quantity)).order();
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(Instant.now());
        orders.saveAndFlush(order);
        ticketIssuanceService.issueForOrder(order);
        return orders.findById(order.getId()).orElseThrow();
    }
}
