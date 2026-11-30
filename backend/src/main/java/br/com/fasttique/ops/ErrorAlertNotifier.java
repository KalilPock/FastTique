package br.com.fasttique.ops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends critical error alerts to Discord, aggregated to at most one alert per
 * minute per error signature (Constitution Principle VI).
 */
@Component
public class ErrorAlertNotifier {

    private static final Logger log = LoggerFactory.getLogger(ErrorAlertNotifier.class);
    private static final Duration AGGREGATION_WINDOW = Duration.ofMinutes(1);

    private final RestClient restClient;
    private final String webhookUrl;
    private final Map<String, Instant> lastAlertAt = new ConcurrentHashMap<>();

    public ErrorAlertNotifier(RestClient.Builder restClientBuilder,
                              @Value("${app.ops.discord-webhook:}") String webhookUrl) {
        this.restClient = restClientBuilder.build();
        this.webhookUrl = webhookUrl;
    }

    public void notifyError(String signature, String message) {
        if (webhookUrl == null || webhookUrl.isBlank()) {
            return;
        }
        String safeSignature = signature == null ? "unknown" : signature;
        Instant now = Instant.now();
        Instant previous = lastAlertAt.get(safeSignature);
        if (previous != null && previous.plus(AGGREGATION_WINDOW).isAfter(now)) {
            return;
        }
        lastAlertAt.put(safeSignature, now);
        try {
            String content = "**FastTique 500** `" + safeSignature + "`\n" + truncate(message);
            restClient.post()
                    .uri(webhookUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("content", content))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException exception) {
            log.warn("Failed to deliver Discord error alert: {}", exception.getMessage());
        }
    }

    private String truncate(String message) {
        if (message == null) {
            return "(sem mensagem)";
        }
        return message.length() <= 1500 ? message : message.substring(0, 1500) + "…";
    }
}
