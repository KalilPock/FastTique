package br.com.fasttique.support;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

/**
 * WireMock stub server for the Brevo transactional e-mail REST API.
 */
public final class WireMockBrevo implements AutoCloseable {

    private final WireMockServer server;

    public WireMockBrevo() {
        this.server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    }

    public WireMockBrevo start() {
        server.start();
        return this;
    }

    public WireMockServer server() {
        return server;
    }

    public String baseUrl() {
        return server.baseUrl();
    }

    public void reset() {
        server.resetAll();
    }

    public void stubSendEmailAccepted(String messageId) {
        server.stubFor(post(urlEqualTo("/v3/smtp/email"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"messageId\":\"" + messageId + "\"}")));
    }

    public void stubSendEmailFailure(int status, String responseBody) {
        server.stubFor(post(urlEqualTo("/v3/smtp/email"))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/json")
                        .withBody(responseBody)));
    }

    @Override
    public void close() {
        server.stop();
    }
}
