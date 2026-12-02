package br.com.fasttique.payment.mock;

import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.webhook.WebhookIngestionService;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.repository.OrderRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Dev/Sandbox-only simulator: approves a mock Pix and delivers a signed webhook
 * through the real ingestion pipeline (signature, audit, idempotency). Disabled
 * automatically when {@code app.payment.mode=mercadopago}.
 */
@RestController
@Profile("!prod")
@ConditionalOnProperty(name = "app.payment.mode", havingValue = "mock", matchIfMissing = true)
@RequestMapping("/api/v1/public/dev")
public class DevMockPaymentController {

    private final OrderRepository orderRepository;
    private final MockPixGateway mockGateway;
    private final WebhookIngestionService ingestionService;
    private final ObjectMapper objectMapper;

    public DevMockPaymentController(OrderRepository orderRepository,
                                    MockPixGateway mockGateway,
                                    WebhookIngestionService ingestionService,
                                    ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.mockGateway = mockGateway;
        this.ingestionService = ingestionService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/orders/{accessToken}/pay")
    public ResponseEntity<Map<String, String>> pay(@PathVariable String accessToken) throws Exception {
        Order order = orderRepository.findByAccessToken(accessToken)
                .orElseThrow(DomainException::orderNotFound);
        if (order.getGatewayPaymentId() == null) {
            throw DomainException.invalidState("Pedido ainda sem cobrança Pix.");
        }
        mockGateway.approve(order.getGatewayPaymentId());

        String body = objectMapper.writeValueAsString(Map.of(
                "action", "payment.updated",
                "data", Map.of("id", order.getGatewayPaymentId())));
        String signature = mockGateway.sign(body);

        var outcome = ingestionService.ingest("mercadopago", body,
                Map.of("x-mock-signature", signature), Map.of(), "127.0.0.1");
        return ResponseEntity.ok(Map.of("result", outcome.name()));
    }
}
