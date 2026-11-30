package br.com.fasttique.notification;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Thin {@link RestClient} adapter for the Brevo transactional e-mail API
 * ({@code POST /v3/smtp/email}) with 3 attempts and explicit timeouts (T080).
 */
@Component
public class BrevoEmailClient {

    private static final int MAX_ATTEMPTS = 3;

    private final RestClient restClient;
    private final String apiKey;
    private final String fromEmail;
    private final String fromName;

    public BrevoEmailClient(RestClient.Builder builder,
                            @Value("${app.brevo.base-url:https://api.brevo.com}") String baseUrl,
                            @Value("${app.brevo.api-key:}") String apiKey,
                            @Value("${app.brevo.from-email:ingressos@fasttique.com.br}") String fromEmail,
                            @Value("${app.brevo.from-name:FastTique Ingressos}") String fromName) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));

        this.restClient = builder
                .baseUrl(baseUrl.replaceAll("/$", ""))
                .requestFactory(requestFactory)
                .build();
        this.apiKey = apiKey;
        this.fromEmail = fromEmail;
        this.fromName = fromName;
    }

    public DeliveryResult sendWithAttachment(String toEmail,
                                             String toName,
                                             String subject,
                                             String htmlContent,
                                             String attachmentName,
                                             byte[] attachmentBytes) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new DeliveryException(1, "BREVO_KEY não configurada");
        }

        Map<String, Object> body = Map.of(
                "sender", Map.of("name", fromName, "email", fromEmail),
                "to", List.of(Map.of("email", toEmail, "name", toName == null ? toEmail : toName)),
                "subject", subject,
                "htmlContent", htmlContent,
                "attachment", List.of(Map.of(
                        "name", attachmentName,
                        "content", Base64.getEncoder().encodeToString(attachmentBytes))));

        RestClientException lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                JsonNode response = restClient.post()
                        .uri("/v3/smtp/email")
                        .header("api-key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(JsonNode.class);
                String messageId = response == null ? null : response.path("messageId").asText(null);
                return new DeliveryResult(messageId, attempt);
            } catch (RestClientResponseException exception) {
                lastError = exception;
                if (exception.getStatusCode().is4xxClientError()
                        && exception.getStatusCode().value() != 429) {
                    throw new DeliveryException(attempt, exception.getMessage(), exception);
                }
            } catch (RestClientException exception) {
                lastError = exception;
            }
        }
        throw new DeliveryException(MAX_ATTEMPTS,
                lastError == null ? "Falha ao enviar e-mail via Brevo" : lastError.getMessage(),
                lastError);
    }

    public record DeliveryResult(String messageId, int attempts) {
    }

    public static final class DeliveryException extends RuntimeException {
        private final int attempts;

        public DeliveryException(int attempts, String message) {
            super(message);
            this.attempts = attempts;
        }

        public DeliveryException(int attempts, String message, Throwable cause) {
            super(message, cause);
            this.attempts = attempts;
        }

        public int attempts() {
            return attempts;
        }
    }
}
