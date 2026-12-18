package br.com.fasttique.payment;

import br.com.fasttique.payment.mercadopago.MercadoPagoCredentials;
import br.com.fasttique.payment.mercadopago.MercadoPagoOAuthClient;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MercadoPagoOAuthClientTest {

    private WireMockServer server;
    private MercadoPagoOAuthClient client;

    @BeforeEach
    void setUp() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        server.stubFor(post(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"access-1","refresh_token":"refresh-1",
                                 "expires_in":3600,"user_id":123}
                                """)));
        server.stubFor(post(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=refresh_token"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"access-2","refresh_token":"refresh-2",
                                 "expires_in":7200,"user_id":123}
                                """)));
        client = new MercadoPagoOAuthClient(RestClient.builder(), server.baseUrl(),
                "client-id", "client-secret", "https://app.fasttique.test/oauth/callback", false);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void exchangesAuthorizationCode() {
        MercadoPagoCredentials credentials = client.exchangeAuthorizationCode("code-1");

        assertEquals("access-1", credentials.accessToken());
        assertEquals("refresh-1", credentials.refreshToken());
        assertEquals("123", credentials.accountId());
        assertNotNull(credentials.expiresAt());
        assertTrue(credentials.expiresAt().isAfter(java.time.Instant.now().plusSeconds(3000)));
    }

    @Test
    void exchangesTestTokenWhenSandboxEnabled() {
        MercadoPagoOAuthClient sandboxClient = new MercadoPagoOAuthClient(
                RestClient.builder(), server.baseUrl(),
                "client-id", "client-secret", "https://app.fasttique.test/oauth/callback", true);

        MercadoPagoCredentials credentials = sandboxClient.exchangeAuthorizationCode("code-1");

        assertEquals("access-1", credentials.accessToken());
        server.verify(postRequestedFor(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("test_token=true")));
    }

    @Test
    void refreshesAccessToken() {
        MercadoPagoCredentials credentials = client.refresh("refresh-1");

        assertEquals("access-2", credentials.accessToken());
        assertEquals("refresh-2", credentials.refreshToken());
        assertNotNull(credentials.expiresAt());
    }
}
