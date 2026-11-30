package br.com.fasttique.payment.mercadopago;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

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
        this.restClient = builder.build();
        this.baseUrl = baseUrl.replaceAll("/$", "");
    }

    public JsonNode createPayment(String accessToken, Map<String, Object> body) {
        return restClient.post()
                .uri(baseUrl + "/v1/payments")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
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
}
