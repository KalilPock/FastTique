package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;

@Component
public class MercadoPagoOAuthClient {

    private final RestClient restClient;
    private final String baseUrl;
    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final boolean testToken;

    public MercadoPagoOAuthClient(RestClient.Builder builder,
                                  @Value("${app.mercado-pago.base-url:https://api.mercadopago.com}") String baseUrl,
                                  @Value("${app.mercado-pago.client-id:}") String clientId,
                                  @Value("${app.mercado-pago.client-secret:}") String clientSecret,
                                  @Value("${app.mercado-pago.oauth-redirect-uri:}") String redirectUri,
                                  @Value("${app.mercado-pago.test-token:false}") boolean testToken) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = builder.requestFactory(requestFactory).build();
        this.baseUrl = baseUrl.replaceAll("/$", "");
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.redirectUri = redirectUri;
        this.testToken = testToken;
    }

    public MercadoPagoCredentials exchangeAuthorizationCode(String code) {
        requireConfiguration();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        if (testToken) {
            // Sandbox credentials: without this the OAuth token is live and test
            // users are rejected with "user_allowed_only_in_test" on payments.
            form.add("test_token", "true");
        }
        return request(form);
    }

    public MercadoPagoCredentials refresh(String refreshToken) {
        requireConfiguration();
        if (!StringUtils.hasText(refreshToken)) {
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "Refresh token do Mercado Pago ausente.");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("refresh_token", refreshToken);
        MercadoPagoCredentials refreshed = request(form);
        if (!refreshed.canRefresh()) {
            return new MercadoPagoCredentials(refreshed.accessToken(), refreshToken,
                    refreshed.expiresAt(), refreshed.accountId());
        }
        return refreshed;
    }

    private MercadoPagoCredentials request(MultiValueMap<String, String> form) {
        JsonNode response = restClient.post()
                .uri(baseUrl + "/oauth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode.class);

        if (response == null || !StringUtils.hasText(response.path("access_token").asText(null))) {
            String message = response == null ? "" : response.path("message").asText("");
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "Mercado Pago não retornou access_token" + (message.isBlank() ? "." : ": " + message));
        }

        long expiresIn = response.path("expires_in").asLong(0);
        Instant expiresAt = expiresIn > 0 ? Instant.now().plusSeconds(expiresIn) : null;
        return new MercadoPagoCredentials(
                response.path("access_token").asText(),
                response.path("refresh_token").asText(null),
                expiresAt,
                response.path("user_id").asText(null));
    }

    private void requireConfiguration() {
        if (!StringUtils.hasText(clientId) || !StringUtils.hasText(clientSecret)
                || !StringUtils.hasText(redirectUri)) {
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "OAuth do Mercado Pago não configurado.");
        }
    }
}
