package br.com.fasttique.payment;

import br.com.fasttique.payment.mercadopago.MercadoPagoClient;
import br.com.fasttique.payment.mercadopago.MercadoPagoGateway;
import br.com.fasttique.payment.mercadopago.MercadoPagoWebhookVerifier;
import br.com.fasttique.payment.port.CreatePixChargeCommand;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.support.WireMockMercadoPago;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MercadoPagoGatewayTest {

    private WireMockMercadoPago mercadoPago;
    private MercadoPagoClient client;
    private MercadoPagoGateway gateway;

    @BeforeEach
    void setUp() {
        mercadoPago = new WireMockMercadoPago().start();
        mercadoPago.server().stubFor(post(urlEqualTo("/v1/payments"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"mp-1","status":"pending",
                                 "point_of_interaction":{"transaction_data":{"qr_code":"pix-code"}}}
                                """)));
        client = new MercadoPagoClient(
                RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()),
                mercadoPago.baseUrl());
        gateway = new MercadoPagoGateway(client,
                new MercadoPagoWebhookVerifier("webhook-secret", new ObjectMapper()),
                "https://api.fasttique.test/webhooks/mercadopago", "");
    }

    @AfterEach
    void tearDown() {
        mercadoPago.close();
    }

    @Test
    void omitsExpirationWhenOrderHoldIsBelowMercadoPagoMinimum() {
        gateway.createPixCharge(command(Instant.now().plus(10, ChronoUnit.MINUTES)));

        assertFalse(lastRequest().contains("date_of_expiration"));
    }

    @Test
    void sendsExpirationWhenThereIsEnoughGatewayValidity() {
        gateway.createPixCharge(command(Instant.now().plus(40, ChronoUnit.MINUTES)));

        assertTrue(lastRequest().contains("date_of_expiration"));
    }

    @Test
    void sendsStableIdempotencyKeyPerOrder() {
        UUID orderId = UUID.randomUUID();
        gateway.createPixCharge(command(orderId, Instant.now().plus(10, ChronoUnit.MINUTES)));

        mercadoPago.server().verify(postRequestedFor(urlEqualTo("/v1/payments"))
                .withHeader("X-Idempotency-Key", equalTo(orderId.toString())));
    }

    @Test
    void cancelsPaymentWithCancelledStatus() {
        mercadoPago.server().stubFor(put(urlEqualTo("/v1/payments/mp-1"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"mp-1","status":"cancelled"}
                                """)));

        gateway.cancelPayment("mp-1", "access-token");

        mercadoPago.server().verify(putRequestedFor(urlEqualTo("/v1/payments/mp-1"))
                .withHeader("Authorization", equalTo("Bearer access-token"))
                .withRequestBody(equalToJson("{\"status\":\"cancelled\"}")));
    }

    @Test
    void sendsBuyerEmailByDefault() {
        gateway.createPixCharge(command(Instant.now().plus(10, ChronoUnit.MINUTES)));

        assertTrue(lastRequest().contains("\"email\":\"maria@example.com\""));
    }

    @Test
    void overridesPayerEmailWithSandboxTestBuyerWhenConfigured() {
        MercadoPagoGateway sandboxGateway = new MercadoPagoGateway(client,
                new MercadoPagoWebhookVerifier("webhook-secret", new ObjectMapper()),
                "https://api.fasttique.test/webhooks/mercadopago",
                "test_buyer@testuser.com");

        sandboxGateway.createPixCharge(command(Instant.now().plus(10, ChronoUnit.MINUTES)));

        assertTrue(lastRequest().contains("\"email\":\"test_buyer@testuser.com\""));
        assertFalse(lastRequest().contains("maria@example.com"));
    }

    @Test
    void excludesBuyerPaidFeesFromOrganizerGatewayFee() {
        mercadoPago.stubGetPayment("mp-1", """
                {"id":"mp-1","status":"approved","transaction_amount":100.00,
                 "external_reference":"order-1","date_approved":"2026-01-01T12:00:00Z",
                 "fee_details":[
                   {"amount":5.00,"fee_payer":"buyer"},
                   {"amount":2.00,"fee_payer":"seller"}
                 ]}
                """);

        var payment = gateway.fetchPayment("mp-1", "access-token");

        assertEquals(200, payment.gatewayFeeCents());
    }

    @Test
    void fallsBackToNetReceivedAmountWhenFeeDetailsAreMissing() {
        mercadoPago.stubGetPayment("mp-1", """
                {"id":"mp-1","status":"approved","transaction_amount":100.00,
                 "application_fee":5.00,"external_reference":"order-1",
                 "date_approved":"2026-01-01T12:00:00Z",
                 "transaction_details":{"net_received_amount":93.00}}
                """);

        var payment = gateway.fetchPayment("mp-1", "access-token");

        assertEquals(200, payment.gatewayFeeCents());
    }

    private String lastRequest() {
        return mercadoPago.server()
                .findAll(postRequestedFor(urlEqualTo("/v1/payments")))
                .get(0)
                .getBodyAsString();
    }

    private CreatePixChargeCommand command(Instant expiresAt) {
        return command(UUID.randomUUID(), expiresAt);
    }

    private CreatePixChargeCommand command(UUID orderId, Instant expiresAt) {
        return new CreatePixChargeCommand(
                orderId,
                UUID.randomUUID(),
                GatewayProvider.MERCADO_PAGO,
                10000,
                500,
                expiresAt,
                "Ingresso FastTique",
                "Maria da Silva",
                "maria@example.com",
                "12345678909",
                "https://api.fasttique.test/webhooks/mercadopago",
                "access-token");
    }
}
