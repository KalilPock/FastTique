package br.com.fasttique.payment.webhook;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.port.GatewayPayment;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.port.PaymentGatewayPort;
import br.com.fasttique.payment.port.PaymentGatewayRegistry;
import br.com.fasttique.payment.port.WebhookVerification;
import br.com.fasttique.payment.security.CredentialCipher;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.repository.OrderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Webhook pipeline: verify -> persist raw audit -> correlate -> re-fetch the
 * authoritative payment at the gateway -> apply state transition -> record the
 * result (contracts §4.1). It is intentionally not transactional so no lock is
 * held while calling the gateway.
 */
@Service
public class WebhookIngestionService {

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final PaymentGatewayRegistry gatewayRegistry;
    private final WebhookLogService webhookLogService;
    private final OrderRepository orderRepository;
    private final OrganizationRepository organizationRepository;
    private final CredentialCipher credentialCipher;
    private final PaymentConfirmationService confirmationService;
    private final ObjectMapper objectMapper;

    public WebhookIngestionService(PaymentGatewayRegistry gatewayRegistry,
                                   WebhookLogService webhookLogService,
                                   OrderRepository orderRepository,
                                   OrganizationRepository organizationRepository,
                                   CredentialCipher credentialCipher,
                                   PaymentConfirmationService confirmationService,
                                   ObjectMapper objectMapper) {
        this.gatewayRegistry = gatewayRegistry;
        this.webhookLogService = webhookLogService;
        this.orderRepository = orderRepository;
        this.organizationRepository = organizationRepository;
        this.credentialCipher = credentialCipher;
        this.confirmationService = confirmationService;
        this.objectMapper = objectMapper;
    }

    public WebhookOutcome ingest(String providerSlug,
                                 String rawBody,
                                 Map<String, String> headers,
                                 Map<String, String> queryParams,
                                 String sourceIp) {
        GatewayProvider provider = gatewayRegistry.fromSlug(providerSlug);
        String body = rawBody == null ? "" : rawBody;
        if (body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Webhook excede o limite de 64 KB.");
        }

        PaymentGatewayPort gateway = gatewayRegistry.resolve(provider);
        WebhookVerification verification = gateway.verifyWebhook(body, headers, queryParams);

        WebhookLog log = webhookLogService.record(provider, sourceIp,
                toJson(filteredHeaders(headers)), toJson(queryParams), body, verification);

        if (!verification.valid()) {
            webhookLogService.complete(log.getId(), WebhookProcessingStatus.REJECTED_SIGNATURE,
                    verification.reason(), null);
            throw new DomainException(DomainErrorCode.WEBHOOK_SIGNATURE_INVALID,
                    "Assinatura do webhook inválida.");
        }

        UUID orderId = null;
        try {
            String externalId = verification.externalId();
            Order order = orderRepository.findByGatewayAndGatewayPaymentId(provider, externalId)
                    .orElse(null);

            String organizerToken = organizerToken(order);
            GatewayPayment payment = gateway.fetchPayment(externalId, organizerToken);

            if (order == null && payment.externalReference() != null) {
                order = findByExternalReference(payment.externalReference());
            }
            if (order == null) {
                webhookLogService.complete(log.getId(), WebhookProcessingStatus.MANUAL_REVIEW,
                        "Pedido não encontrado para o pagamento " + externalId, null);
                return WebhookOutcome.MANUAL_REVIEW;
            }
            orderId = order.getId();

            WebhookOutcome outcome = apply(order, payment);
            WebhookProcessingStatus status = switch (outcome) {
                case PROCESSED -> WebhookProcessingStatus.PROCESSED;
                case DUPLICATE -> WebhookProcessingStatus.DUPLICATE;
                case IGNORED -> WebhookProcessingStatus.IGNORED;
                case MANUAL_REVIEW -> WebhookProcessingStatus.MANUAL_REVIEW;
            };
            webhookLogService.complete(log.getId(), status,
                    "gateway status=" + payment.status(), orderId);
            return outcome;
        } catch (RuntimeException exception) {
            webhookLogService.complete(log.getId(), WebhookProcessingStatus.FAILED,
                    exception.getClass().getSimpleName() + ": " + exception.getMessage(), orderId);
            throw exception;
        }
    }

    private WebhookOutcome apply(Order order, GatewayPayment payment) {
        String status = payment.status() == null ? "" : payment.status();
        if ("approved".equals(status)) {
            return switch (confirmationService.confirm(order.getId(), payment)) {
                case PAID -> WebhookOutcome.PROCESSED;
                case PAID_LATE -> WebhookOutcome.MANUAL_REVIEW;
                case ALREADY_PROCESSED -> WebhookOutcome.DUPLICATE;
                case AMOUNT_MISMATCH -> WebhookOutcome.MANUAL_REVIEW;
                case REFUNDED, IGNORED -> WebhookOutcome.IGNORED;
            };
        }
        if ("refunded".equals(status) || "charged_back".equals(status)) {
            confirmationService.refund(order.getId(), "Webhook do gateway: " + status);
            return WebhookOutcome.PROCESSED;
        }
        return WebhookOutcome.IGNORED;
    }

    private Order findByExternalReference(String externalReference) {
        try {
            return orderRepository.findById(UUID.fromString(externalReference)).orElse(null);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private String organizerToken(Order order) {
        if (order == null) {
            return null;
        }
        return organizationRepository.findById(order.getOrganizationId())
                .map(Organization::getGatewayCredentialsEnc)
                .map(credentialCipher::decrypt)
                .orElse(null);
    }

    private Map<String, String> filteredHeaders(Map<String, String> headers) {
        Map<String, String> filtered = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String key = entry.getKey().toLowerCase(java.util.Locale.ROOT);
            if (key.equals("x-signature") || key.equals("x-request-id")
                    || key.equals("content-type") || key.equals("user-agent")
                    || key.equals("x-mock-signature")) {
                filtered.put(key, entry.getValue());
            }
        }
        return filtered;
    }

    private JsonNode toJson(Map<String, String> values) {
        Map<String, String> safe = new HashMap<>(values == null ? Map.of() : values);
        return objectMapper.valueToTree(safe);
    }
}
