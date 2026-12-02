package br.com.fasttique.payment.mercadopago;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MercadoPagoCredentials(
        String accessToken,
        String refreshToken,
        Instant expiresAt,
        String accountId) {

    public boolean hasAccessToken() {
        return accessToken != null && !accessToken.isBlank();
    }

    public boolean canRefresh() {
        return refreshToken != null && !refreshToken.isBlank();
    }

    public boolean needsRefresh(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now.plusSeconds(60));
    }
}
