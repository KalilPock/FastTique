package br.com.fasttique.payment.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily redaction of webhook payloads past the retention window (P1.10).
 */
@Component
public class WebhookRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(WebhookRetentionJob.class);

    private final WebhookRetentionService retentionService;

    public WebhookRetentionJob(WebhookRetentionService retentionService) {
        this.retentionService = retentionService;
    }

    @Scheduled(cron = "${app.webhook.retention-cron:0 30 3 * * *}")
    public void redactExpired() {
        try {
            int redacted = retentionService.redactExpired();
            if (redacted > 0) {
                log.info("Redigidos {} webhook_logs fora da janela de retenção.", redacted);
            }
        } catch (RuntimeException exception) {
            log.warn("Falha ao redigir webhook_logs expirados: {}", exception.getMessage());
        }
    }
}
