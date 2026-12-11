package br.com.fasttique.payment.webhook;

import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single webhook entry point per provider (contracts §4.1). The raw body is read
 * as a String and never re-serialized before signature verification. The body is
 * capped before allocation so an oversized request is rejected at the edge.
 */
@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final WebhookIngestionService ingestionService;

    public WebhookController(WebhookIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping("/{provider}")
    public ResponseEntity<Map<String, String>> receive(@PathVariable String provider,
                                                       HttpServletRequest request) throws IOException {
        String rawBody = readLimitedBody(request);

        Map<String, String> headers = new LinkedHashMap<>();
        Enumeration<String> names = request.getHeaderNames();
        while (names != null && names.hasMoreElements()) {
            String name = names.nextElement();
            headers.put(name, request.getHeader(name));
        }

        Map<String, String> queryParams = new LinkedHashMap<>();
        request.getParameterMap().forEach((key, value) ->
                queryParams.put(key, value.length == 0 ? "" : value[0]));

        WebhookOutcome outcome = ingestionService.ingest(provider, rawBody, headers,
                queryParams, clientIp(request));
        return ResponseEntity.ok(Map.of("result", outcome.name()));
    }

    private String readLimitedBody(HttpServletRequest request) throws IOException {
        long declaredLength = request.getContentLengthLong();
        if (declaredLength > MAX_BODY_BYTES) {
            throw bodyTooLarge();
        }
        byte[] bytes = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
            throw bodyTooLarge();
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private DomainException bodyTooLarge() {
        return new DomainException(DomainErrorCode.VALIDATION_ERROR,
                "Webhook excede o limite de 64 KB.");
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
