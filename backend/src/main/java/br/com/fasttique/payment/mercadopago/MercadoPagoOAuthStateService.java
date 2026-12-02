package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Component
public class MercadoPagoOAuthStateService {

    private static final Duration MAX_AGE = Duration.ofMinutes(10);

    private final byte[] secret;

    public MercadoPagoOAuthStateService(@Value("${app.security.jwt-secret}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String create(UUID organizationId) {
        String payload = organizationId + ":" + Instant.now().getEpochSecond();
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encoded + "." + sign(encoded);
    }

    public UUID validate(String state) {
        if (state == null || state.isBlank()) {
            throw invalidState();
        }
        String[] parts = state.split("\\.", 2);
        if (parts.length != 2 || !MessageDigest.isEqual(sign(parts[0]).getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            throw invalidState();
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            String[] values = payload.split(":", 2);
            Instant issuedAt = Instant.ofEpochSecond(Long.parseLong(values[1]));
            if (issuedAt.isBefore(Instant.now().minus(MAX_AGE))) {
                throw invalidState();
            }
            return UUID.fromString(values[0]);
        } catch (IllegalArgumentException | java.time.DateTimeException exception) {
            throw invalidState();
        }
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Falha ao assinar state do OAuth", exception);
        }
    }

    private DomainException invalidState() {
        return new DomainException(DomainErrorCode.VALIDATION_ERROR, "State do OAuth inválido ou expirado.");
    }
}
