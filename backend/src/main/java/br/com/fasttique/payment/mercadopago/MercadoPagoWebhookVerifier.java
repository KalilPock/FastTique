package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.port.WebhookVerification;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

/**
 * Mercado Pago {@code x-signature} verification (contracts/api-contracts.md
 * §4.1): manifest {@code id:<data.id>;request-id:<x-request-id>;ts:<ts>;}
 * signed with HMAC-SHA256 and compared in constant time.
 */
@Component
public class MercadoPagoWebhookVerifier {

    private final String secret;
    private final ObjectMapper objectMapper;

    public MercadoPagoWebhookVerifier(
            @Value("${app.mercado-pago.webhook-secret:}") String secret,
            ObjectMapper objectMapper) {
        this.secret = secret;
        this.objectMapper = objectMapper;
    }

    public WebhookVerification verify(String rawBody,
                                      Map<String, String> headers,
                                      Map<String, String> queryParams) {
        if (secret == null || secret.isBlank()) {
            return WebhookVerification.invalid(GatewayProvider.MERCADO_PAGO, "webhook secret não configurado");
        }
        String signature = header(headers, "x-signature");
        String requestId = header(headers, "x-request-id");
        String dataId = queryParams.get("data.id");
        if (dataId == null || dataId.isBlank()) {
            dataId = jsonDataId(rawBody);
        }
        if (signature == null || signature.isBlank() || dataId == null || dataId.isBlank()) {
            return WebhookVerification.invalid(GatewayProvider.MERCADO_PAGO, "assinatura ou data.id ausente");
        }

        String ts = null;
        String v1 = null;
        for (String part : signature.split(",")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2) {
                if (pair[0].trim().equals("ts")) {
                    ts = pair[1].trim();
                } else if (pair[0].trim().equals("v1")) {
                    v1 = pair[1].trim();
                }
            }
        }
        if (ts == null || v1 == null) {
            return WebhookVerification.invalid(GatewayProvider.MERCADO_PAGO, "formato de x-signature inválido");
        }

        String manifest = "id:" + dataId + ";request-id:" + (requestId == null ? "" : requestId) + ";ts:" + ts + ";";
        String expected = hmacHex(manifest);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                v1.getBytes(StandardCharsets.UTF_8))) {
            return WebhookVerification.invalid(GatewayProvider.MERCADO_PAGO, "assinatura inválida");
        }

        String eventType = queryParams.get("type");
        if (eventType == null) {
            eventType = jsonAction(rawBody);
        }
        if (eventType == null) {
            eventType = "payment.updated";
        }
        String dedupeKey = GatewayProvider.MERCADO_PAGO + ":" + dataId + ":" + eventType;
        return WebhookVerification.valid(GatewayProvider.MERCADO_PAGO, eventType, dataId, dedupeKey);
    }

    private String header(Map<String, String> headers, String name) {
        String value = headers.get(name);
        if (value != null) {
            return value;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String jsonDataId(String rawBody) {
        try {
            JsonNode node = objectMapper.readTree(rawBody);
            return node.path("data").path("id").asText(null);
        } catch (Exception exception) {
            return null;
        }
    }

    private String jsonAction(String rawBody) {
        try {
            return objectMapper.readTree(rawBody).path("action").asText(null);
        } catch (Exception exception) {
            return null;
        }
    }

    private String hmacHex(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Falha ao verificar assinatura Mercado Pago", exception);
        }
    }
}
