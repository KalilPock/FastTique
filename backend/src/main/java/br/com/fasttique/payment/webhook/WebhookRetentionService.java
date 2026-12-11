package br.com.fasttique.payment.webhook;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Bounds PII retention on the append-only webhook audit (P1.10). Rows are never
 * deleted; sensitive fields are erased through the controlled V4 function.
 */
@Service
public class WebhookRetentionService {

    private final WebhookLogRepository repository;
    private final int retentionDays;

    public WebhookRetentionService(WebhookLogRepository repository,
                                   @Value("${app.webhook.retention-days:90}") int retentionDays) {
        this.repository = repository;
        this.retentionDays = retentionDays;
    }

    @Transactional
    public int redactExpired() {
        if (retentionDays <= 0) {
            return 0;
        }
        return repository.redactBefore(Instant.now().minus(Duration.ofDays(retentionDays)));
    }

    @Transactional
    public int redactBefore(Instant cutoff) {
        return repository.redactBefore(cutoff);
    }
}
