package br.com.fasttique.sales.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Recovers lost/delayed webhooks by actively re-querying pending payments
 * (P1.7). Runs after an initial delay so application startup is not blocked.
 */
@Component
public class PaymentReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentReconciliationJob.class);

    private final PaymentReconciliationService reconciliationService;
    private final boolean enabled;
    private final int minAgeSeconds;
    private final int lateWindowSeconds;
    private final int batchSize;

    public PaymentReconciliationJob(PaymentReconciliationService reconciliationService,
                                    @Value("${app.sales.reconciliation-enabled:true}") boolean enabled,
                                    @Value("${app.sales.reconciliation-min-age-seconds:60}") int minAgeSeconds,
                                    @Value("${app.sales.reconciliation-late-window-seconds:86400}") int lateWindowSeconds,
                                    @Value("${app.sales.reconciliation-batch-size:50}") int batchSize) {
        this.reconciliationService = reconciliationService;
        this.enabled = enabled;
        this.minAgeSeconds = minAgeSeconds;
        this.lateWindowSeconds = lateWindowSeconds;
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${app.sales.reconciliation-interval-ms:120000}",
            initialDelayString = "${app.sales.reconciliation-initial-delay-ms:60000}")
    public void reconcile() {
        if (!enabled) {
            return;
        }
        try {
            int processed = reconciliationService.reconcile(minAgeSeconds, lateWindowSeconds, batchSize);
            if (processed > 0) {
                log.info("Reconciliação ativa confirmou {} pedido(s) pendente(s).", processed);
            }
        } catch (RuntimeException exception) {
            log.warn("Falha na reconciliação ativa de pagamentos: {}", exception.getMessage());
        }
    }
}
