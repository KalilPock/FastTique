package br.com.fasttique.payment.webhook;

import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.port.WebhookVerification;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Persists the append-only webhook audit row <em>before</em> any business rule
 * (Constitution Principle VI). The result update is the single permitted
 * mutation on that row (V2 trigger).
 */
@Service
public class WebhookLogService {

    private final WebhookLogRepository repository;
    private final ObjectMapper objectMapper;

    public WebhookLogService(WebhookLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public WebhookLog record(GatewayProvider provider,
                             String sourceIp,
                             JsonNode headers,
                             JsonNode queryParams,
                             String rawBody,
                             WebhookVerification verification) {
        WebhookLog log = new WebhookLog();
        log.setProvider(provider);
        log.setSourceIp(sourceIp);
        log.setHeaders(headers);
        log.setQueryParams(queryParams);
        log.setRawBody(rawBody == null ? "" : rawBody);
        log.setPayload(parse(rawBody));
        log.setSignatureValid(verification.valid());
        log.setEventType(verification.eventType());
        log.setExternalId(verification.externalId());
        log.setDedupeKey(verification.dedupeKey());
        log.setProcessingStatus(WebhookProcessingStatus.RECEIVED);
        return repository.save(log);
    }

    @Transactional
    public void complete(Long logId,
                         WebhookProcessingStatus status,
                         String note,
                         UUID orderId) {
        WebhookLog log = repository.findById(logId).orElse(null);
        if (log == null || log.getProcessingStatus() != WebhookProcessingStatus.RECEIVED) {
            return;
        }
        log.setProcessingStatus(status);
        log.setProcessedAt(Instant.now());
        log.setProcessingNote(truncate(note));
        log.setOrderId(orderId);
        repository.save(log);
    }

    private JsonNode parse(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(rawBody);
        } catch (Exception exception) {
            return null;
        }
    }

    private String truncate(String note) {
        if (note == null) {
            return null;
        }
        return note.length() <= 500 ? note : note.substring(0, 500);
    }
}
