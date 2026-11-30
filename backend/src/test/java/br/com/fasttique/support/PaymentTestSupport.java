package br.com.fasttique.support;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.payment.mock.MockPixGateway;
import br.com.fasttique.payment.webhook.WebhookIngestionService;
import br.com.fasttique.payment.webhook.WebhookOutcome;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.service.CheckoutService;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

/**
 * Shared helpers for the US2 payment/webhook integration tests. Uses the real
 * checkout, mock Pix gateway and webhook ingestion pipeline (signature, audit,
 * idempotency) instead of calling the confirmation service directly.
 */
public abstract class PaymentTestSupport extends PostgresSpringSupport {

    @Autowired
    protected CheckoutService checkoutService;

    @Autowired
    protected MockPixGateway mockGateway;

    @Autowired
    protected WebhookIngestionService webhookIngestionService;

    protected Order checkoutOrder(Event event, int quantity) {
        return checkoutService.checkout(command(event, quantity)).order();
    }

    protected String webhookBody(String gatewayPaymentId) {
        return "{\"action\":\"payment.updated\",\"data\":{\"id\":\"" + gatewayPaymentId + "\"}}";
    }

    protected WebhookOutcome deliverWebhook(String gatewayPaymentId) {
        String body = webhookBody(gatewayPaymentId);
        return webhookIngestionService.ingest("mercadopago", body,
                Map.of("x-mock-signature", mockGateway.sign(body)), Map.of(), "127.0.0.1");
    }

    protected WebhookOutcome approveAndDeliver(Order order) {
        mockGateway.approve(order.getGatewayPaymentId());
        return deliverWebhook(order.getGatewayPaymentId());
    }
}
