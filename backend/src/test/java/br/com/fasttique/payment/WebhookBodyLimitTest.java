package br.com.fasttique.payment;

import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.webhook.WebhookController;
import br.com.fasttique.payment.webhook.WebhookIngestionService;
import br.com.fasttique.payment.webhook.WebhookOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * P1.9: the webhook body must be rejected before allocating an oversized payload.
 */
class WebhookBodyLimitTest {

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final WebhookIngestionService ingestionService = mock(WebhookIngestionService.class);

    private final WebhookController controller = new WebhookController(ingestionService);

    @Test
    void rejectsDeclaredContentLengthAboveLimitWithoutProcessing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/webhooks/mercadopago");
        request.setContent(new byte[MAX_BODY_BYTES + 1]);

        DomainException exception = assertThrows(DomainException.class,
                () -> controller.receive("mercadopago", request));

        assertEquals(DomainErrorCode.VALIDATION_ERROR, exception.code());
        verifyNoInteractions(ingestionService);
    }

    @Test
    void rejectsStreamAboveLimitWhenContentLengthIsUnknown() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/webhooks/mercadopago") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent(new byte[MAX_BODY_BYTES + 1]);

        DomainException exception = assertThrows(DomainException.class,
                () -> controller.receive("mercadopago", request));

        assertEquals(DomainErrorCode.VALIDATION_ERROR, exception.code());
        verifyNoInteractions(ingestionService);
    }

    @Test
    void processesBodyWithinLimit() throws Exception {
        when(ingestionService.ingest(eq("mercadopago"), anyString(), anyMap(), anyMap(), anyString()))
                .thenReturn(WebhookOutcome.IGNORED);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/webhooks/mercadopago");
        request.setContent("{\"data\":{\"id\":\"mp-1\"}}".getBytes(StandardCharsets.UTF_8));

        controller.receive("mercadopago", request);

        verify(ingestionService).ingest(eq("mercadopago"), anyString(), anyMap(), anyMap(), anyString());
    }
}
