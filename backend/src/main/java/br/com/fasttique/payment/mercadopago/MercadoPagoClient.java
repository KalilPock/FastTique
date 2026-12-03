package br.com.fasttique.payment.mercadopago;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/**
 * Thin {@link RestClient} wrapper for the Mercado Pago Payments API. No gateway
 * SDK is used (plan.md Primary Dependencies).
 */
@Component
public class MercadoPagoClient {

    private final RestClient restClient;
    private final String baseUrl;

    public MercadoPagoClient(RestClient.Builder builder,
                             @Value("${app.mercado-pago.base-url:https://api.mercadopago.com}") String baseUrl) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = builder.requestFactory(requestFactory).build();
        this.baseUrl = baseUrl.replaceAll("/$", "");
    }

    public JsonNode createPayment(String accessToken, String idempotencyKey, Map<String, Object> body) {
        return restClient.post()
                .uri(baseUrl + "/v1/payments")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .header("X-Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
    }

    public JsonNode getPayment(String accessToken, String paymentId) {
        return restClient.get()
                .uri(baseUrl + "/v1/payments/{id}", paymentId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .body(JsonNode.class);
    }

    public JsonNode cancelPayment(String accessToken, String paymentId) {
        return restClient.put()
                .uri(baseUrl + "/v1/payments/{id}", paymentId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("status", "cancelled"))
                .retrieve()
                .body(JsonNode.class);
    }
}
