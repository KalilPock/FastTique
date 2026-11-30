package br.com.fasttique.support;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

/**
 * WireMock stub server for the Mercado Pago Payments API.
 */
public final class WireMockMercadoPago implements AutoCloseable {

    private final WireMockServer server;

    public WireMockMercadoPago() {
        this.server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    }

    public WireMockMercadoPago start() {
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

    public void stubCreatePix(String expectedRequestBody, String responseBody) {
        server.stubFor(post(urlEqualTo("/v1/payments"))
                .withRequestBody(equalToJson(expectedRequestBody, true, true))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(responseBody)));
    }

    public void stubGetPayment(String paymentId, String responseBody) {
        server.stubFor(get(urlEqualTo("/v1/payments/" + paymentId))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(responseBody)));
    }

    public void stubCreatePixFailure(int status, String responseBody) {
        server.stubFor(post(urlEqualTo("/v1/payments"))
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
