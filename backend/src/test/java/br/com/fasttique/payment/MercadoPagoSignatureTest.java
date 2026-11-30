package br.com.fasttique.payment;

import br.com.fasttique.payment.mercadopago.MercadoPagoWebhookVerifier;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.port.WebhookVerification;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T065: Mercado Pago {@code x-signature} HMAC-SHA256 verification against
 * {@code id:<data.id>;request-id:<x-request-id>;ts:<ts>;}.
 */
class MercadoPagoSignatureTest {

    private static final String SECRET = "mp-webhook-secret-test";

    private final MercadoPagoWebhookVerifier verifier =
            new MercadoPagoWebhookVerifier(SECRET, new ObjectMapper());

    @Test
    void acceptsValidSignatureWithQueryDataId() {
        String dataId = "123456789";
        String requestId = "req-abc-123";
        String ts = "1735689600";
        String v1 = hmac("id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";");

        WebhookVerification result = verifier.verify(
                "{\"action\":\"payment.updated\",\"data\":{\"id\":\"123456789\"}}",
                Map.of("x-signature", "ts=" + ts + ",v1=" + v1, "x-request-id", requestId),
                Map.of("data.id", dataId, "type", "payment"));

        assertTrue(result.valid());
        assertEquals(GatewayProvider.MERCADO_PAGO, result.provider());
        assertEquals(dataId, result.externalId());
        assertEquals("payment", result.eventType());
        assertEquals("MERCADO_PAGO:123456789:payment", result.dedupeKey());
    }

    @Test
    void rejectsTamperedSignature() {
        String v1 = hmac("id:123;request-id:req-1;ts:100;");

        WebhookVerification result = verifier.verify(
                "{\"data\":{\"id\":\"123\"}}",
                Map.of("x-signature", "ts=100,v1=" + v1, "x-request-id", "req-2"),
                Map.of("data.id", "123"));

        assertFalse(result.valid());
    }

    @Test
    void rejectsMissingSignatureOrMalformedHeader() {
        WebhookVerification missing = verifier.verify("{}", Map.of(), Map.of("data.id", "123"));
        WebhookVerification malformed = verifier.verify("{}", Map.of("x-signature", "invalid"),
                Map.of("data.id", "123"));

        assertFalse(missing.valid());
        assertFalse(malformed.valid());
    }

    @Test
    void rejectsWhenSecretIsBlank() {
        MercadoPagoWebhookVerifier unconfigured = new MercadoPagoWebhookVerifier("", new ObjectMapper());
        WebhookVerification result = unconfigured.verify("{}", Map.of("x-signature", "ts=1,v1=aa"),
                Map.of("data.id", "123"));

        assertFalse(result.valid());
    }

    private String hmac(String manifest) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
