package br.com.fasttique.payment.mock;

import br.com.fasttique.payment.port.CreatePixChargeCommand;
import br.com.fasttique.payment.port.GatewayPayment;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.port.PaymentGatewayPort;
import br.com.fasttique.payment.port.PixCharge;
import br.com.fasttique.payment.port.WebhookVerification;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Functional Sandbox Pix adapter used when {@code app.payment.mode=mock}
 * (default). It generates a real copy-and-paste payload, keeps payment state in
 * memory, signs webhooks with HMAC-SHA256 and supports a dev-only approval
 * endpoint. The domain only sees the {@link PaymentGatewayPort} abstraction, so
 * switching to Mercado Pago is a configuration change.
 */
@Component
@ConditionalOnProperty(name = "app.payment.mode", havingValue = "mock", matchIfMissing = true)
public class MockPixGateway implements PaymentGatewayPort {

    private static final String HEADER = "x-mock-signature";

    private final ObjectMapper objectMapper;
    private final String webhookSecret;
    private final Map<String, MockPayment> payments = new ConcurrentHashMap<>();

    public MockPixGateway(ObjectMapper objectMapper,
                          @Value("${app.payment.mock-webhook-secret:dev-mock-webhook-secret}") String webhookSecret) {
        this.objectMapper = objectMapper;
        this.webhookSecret = webhookSecret;
    }

    @Override
    public GatewayProvider provider() {
        return GatewayProvider.MERCADO_PAGO;
    }

    @Override
    public PixCharge createPixCharge(CreatePixChargeCommand command) {
        String paymentId = "mock-" + UUID.randomUUID();
        String copyPaste = "00020126580014br.gov.bcb.pix0136"
                + command.orderId()
                + "5204000053039865802BR5913FASTTIQUE6009PARANAGUA62070503***6304ABCD";
        MockPayment payment = new MockPayment(paymentId, command.orderId().toString(),
                command.totalChargedCents(), command.expiresAt());
        payments.put(paymentId, payment);
        return new PixCharge(paymentId, copyPaste, command.expiresAt(), "pending");
    }

    @Override
    public GatewayPayment fetchPayment(String gatewayPaymentId, String organizerAccessToken) {
        MockPayment payment = payments.get(gatewayPaymentId);
        if (payment == null) {
            return new GatewayPayment(gatewayPaymentId, null, "pending", 0, null, null);
        }
        Integer fee = payment.status.equals("approved")
                ? (int) Math.round(payment.amountCents * 0.0099)
                : null;
        return new GatewayPayment(payment.id, payment.externalReference, payment.status,
                payment.amountCents, fee, payment.approvedAt);
    }

    @Override
    public WebhookVerification verifyWebhook(String rawBody,
                                             Map<String, String> headers,
                                             Map<String, String> queryParams) {
        String signature = header(headers, HEADER);
        if (signature == null || signature.isBlank()) {
            return WebhookVerification.invalid(provider(), "assinatura ausente");
        }
        String expected = sign(rawBody);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            return WebhookVerification.invalid(provider(), "assinatura inválida");
        }

        String externalId = queryParams.get("data.id");
        String eventType = queryParams.get("type");
        try {
            JsonNode payload = objectMapper.readTree(rawBody);
            if (externalId == null && payload != null) {
                externalId = text(payload, "data", "id");
            }
            if (eventType == null && payload != null) {
                eventType = payload.path("action").asText(null);
            }
        } catch (Exception ignored) {
            // Signature is valid; correlation falls back to query params.
        }
        if (externalId == null || externalId.isBlank()) {
            return WebhookVerification.invalid(provider(), "external id ausente");
        }
        String dedupeKey = provider() + ":" + externalId + ":" + (eventType == null ? "payment.updated" : eventType);
        return WebhookVerification.valid(provider(),
                eventType == null ? "payment.updated" : eventType, externalId, dedupeKey);
    }

    /** Marks a mock payment as approved (used by the dev-only simulator). */
    public void approve(String gatewayPaymentId) {
        MockPayment payment = payments.get(gatewayPaymentId);
        if (payment != null) {
            payment.status = "approved";
            payment.approvedAt = Instant.now();
        }
    }

    /** Marks a mock payment as refunded (used by sandbox/test flows). */
    public void refund(String gatewayPaymentId) {
        MockPayment payment = payments.get(gatewayPaymentId);
        if (payment != null) {
            payment.status = "refunded";
        }
    }

    public String sign(String rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Falha ao assinar webhook mock", exception);
        }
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

    private String text(JsonNode node, String... path) {
        JsonNode current = node;
        for (String segment : path) {
            current = current.path(segment);
        }
        return current.isMissingNode() || current.isNull() ? null : current.asText();
    }

    private static final class MockPayment {
        private final String id;
        private final String externalReference;
        private final int amountCents;
        private final Instant expiresAt;
        private volatile String status = "pending";
        private volatile Instant approvedAt;

        private MockPayment(String id, String externalReference, int amountCents, Instant expiresAt) {
            this.id = id;
            this.externalReference = externalReference;
            this.amountCents = amountCents;
            this.expiresAt = expiresAt;
        }
    }
}
