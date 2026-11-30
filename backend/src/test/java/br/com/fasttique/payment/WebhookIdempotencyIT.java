package br.com.fasttique.payment;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.webhook.WebhookLog;
import br.com.fasttique.payment.webhook.WebhookLogRepository;
import br.com.fasttique.payment.webhook.WebhookOutcome;
import br.com.fasttique.payment.webhook.WebhookProcessingStatus;
import br.com.fasttique.sales.domain.EmailStatus;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.support.PaymentTestSupport;
import br.com.fasttique.support.WireMockBrevo;
import br.com.fasttique.ticketing.domain.Ticket;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * T066: duplicate/concurrent webhook deliveries must produce a single payment
 * transition, N unique tickets, one e-mail and one audit row per delivery.
 */
class WebhookIdempotencyIT extends PaymentTestSupport {

    private static final WireMockBrevo BREVO = new WireMockBrevo().start();

    @DynamicPropertySource
    static void brevo(DynamicPropertyRegistry registry) {
        registry.add("app.brevo.base-url", BREVO::baseUrl);
        registry.add("app.brevo.api-key", () -> "test-brevo-key");
    }

    @Autowired
    private WebhookLogRepository webhookLogs;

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
    void concurrentDuplicateDeliveriesConfirmOnceAndSendOneEmail() throws Exception {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        Order order = checkoutOrder(event, 2);
        String paymentId = order.getGatewayPaymentId();
        mockGateway.approve(paymentId);

        int deliveries = 2;
        ExecutorService pool = Executors.newFixedThreadPool(deliveries);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<WebhookOutcome>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < deliveries; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return deliverWebhook(paymentId);
                }));
            }
            start.countDown();
            List<WebhookOutcome> outcomes = new ArrayList<>();
            for (Future<WebhookOutcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }

            assertEquals(1, outcomes.stream().filter(o -> o == WebhookOutcome.PROCESSED).count());
            assertEquals(1, outcomes.stream().filter(o -> o == WebhookOutcome.DUPLICATE).count());
        } finally {
            pool.shutdownNow();
        }

        Order confirmed = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID, confirmed.getStatus());

        List<Ticket> issued = tickets.findByOrderIdOrderByTicketIndexAsc(order.getId());
        assertEquals(2, issued.size());
        Set<Short> indexes = issued.stream().map(Ticket::getTicketIndex).collect(Collectors.toSet());
        assertEquals(Set.of((short) 1, (short) 2), indexes);
        assertEquals(2, issued.stream().map(Ticket::getQrToken).distinct().count());

        List<WebhookLog> logs = webhookLogs.findByProviderAndExternalId(
                GatewayProvider.MERCADO_PAGO, paymentId);
        assertEquals(2, logs.size());
        Set<WebhookProcessingStatus> statuses = logs.stream()
                .map(WebhookLog::getProcessingStatus)
                .collect(Collectors.toSet());
        assertEquals(Set.of(WebhookProcessingStatus.PROCESSED, WebhookProcessingStatus.DUPLICATE), statuses);

        awaitEmailSent(order.getId());
        BREVO.server().verify(1, postRequestedFor(urlEqualTo("/v3/smtp/email")));
    }

    private void awaitEmailSent(UUID orderId) throws InterruptedException {
        for (int attempt = 0; attempt < 200; attempt++) {
            EmailStatus status = orders.findById(orderId).orElseThrow().getEmailStatus();
            if (status == EmailStatus.SENT) {
                return;
            }
            Thread.sleep(50);
        }
        fail("E-mail do pedido não foi enviado dentro do tempo esperado.");
    }
}
