package br.com.fasttique.payment;

import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.webhook.WebhookLog;
import br.com.fasttique.payment.webhook.WebhookLogRepository;
import br.com.fasttique.payment.webhook.WebhookProcessingStatus;
import br.com.fasttique.payment.webhook.WebhookRetentionService;
import br.com.fasttique.support.PostgresSpringSupport;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * P1.10: completed deliveries older than the retention window are redacted while
 * the audit metadata stays immutable and DELETE remains blocked.
 */
class WebhookRetentionIT extends PostgresSpringSupport {

    @Autowired
    private WebhookLogRepository webhookLogs;

    @Autowired
    private WebhookRetentionService retentionService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void redactsOldPayloadsAndKeepsRecentOnes() {
        WebhookLog old = newLog(Instant.now().minus(100, ChronoUnit.DAYS));
        WebhookLog recent = newLog(Instant.now().minus(1, ChronoUnit.DAYS));

        int redacted = retentionService.redactBefore(Instant.now().minus(30, ChronoUnit.DAYS));
        assertEquals(1, redacted);

        WebhookLog redactedLog = webhookLogs.findById(old.getId()).orElseThrow();
        assertEquals(WebhookProcessingStatus.REDACTED, redactedLog.getProcessingStatus());
        assertEquals("", redactedLog.getRawBody());
        assertNull(redactedLog.getPayload());
        assertNull(redactedLog.getSourceIp());
        assertEquals(0, redactedLog.getHeaders().size());
        assertEquals(0, redactedLog.getQueryParams().size());
        assertEquals(GatewayProvider.MERCADO_PAGO, redactedLog.getProvider());
        assertEquals("mp-old", redactedLog.getExternalId());

        WebhookLog untouched = webhookLogs.findById(recent.getId()).orElseThrow();
        assertEquals(WebhookProcessingStatus.PROCESSED, untouched.getProcessingStatus());
        assertEquals("{\"data\":{\"id\":\"mp-recent\"}}", untouched.getRawBody());
    }

    @Test
    void deleteRemainsBlockedAfterRedaction() {
        WebhookLog log = newLog(Instant.now().minus(100, ChronoUnit.DAYS));
        retentionService.redactBefore(Instant.now().minus(30, ChronoUnit.DAYS));

        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from webhook_logs where id = ?", log.getId()));
    }

    private WebhookLog newLog(Instant receivedAt) {
        WebhookLog log = new WebhookLog();
        log.setProvider(GatewayProvider.MERCADO_PAGO);
        log.setReceivedAt(receivedAt);
        log.setSourceIp("203.0.113.10");
        var headers = JsonNodeFactory.instance.objectNode();
        headers.put("authorization", "Bearer secret");
        log.setHeaders(headers);
        var query = JsonNodeFactory.instance.objectNode();
        query.put("data.id", receivedAt.toEpochMilli() + "-" + Math.random());
        log.setQueryParams(query);
        String externalId = receivedAt.isBefore(Instant.now().minus(90, ChronoUnit.DAYS))
                ? "mp-old" : "mp-recent";
        log.setRawBody("{\"data\":{\"id\":\"" + externalId + "\"}}");
        var payload = JsonNodeFactory.instance.objectNode();
        payload.put("id", externalId);
        log.setPayload(payload);
        log.setSignatureValid(true);
        log.setEventType("payment.updated");
        log.setExternalId(externalId);
        log.setDedupeKey("MERCADO_PAGO:" + externalId);
        if (receivedAt.isBefore(Instant.now().minus(90, ChronoUnit.DAYS))) {
            log.setProcessingStatus(WebhookProcessingStatus.PROCESSED);
            log.setProcessedAt(receivedAt.plusSeconds(1));
        } else {
            log.setProcessingStatus(WebhookProcessingStatus.PROCESSED);
            log.setProcessedAt(receivedAt.plusSeconds(1));
        }
        return webhookLogs.saveAndFlush(log);
    }
}
