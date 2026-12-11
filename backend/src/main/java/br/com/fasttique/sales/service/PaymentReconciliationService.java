package br.com.fasttique.sales.service;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.payment.mercadopago.MercadoPagoCredentialService;
import br.com.fasttique.payment.port.GatewayPayment;
import br.com.fasttique.payment.port.PaymentGatewayPort;
import br.com.fasttique.payment.port.PaymentGatewayRegistry;
import br.com.fasttique.payment.webhook.PaymentStatusApplier;
import br.com.fasttique.payment.webhook.WebhookOutcome;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Active payment reconciliation (P1.7). Pending orders are re-queried at the
 * gateway so a lost/delayed webhook cannot leave a paid Pix stuck. The actual
 * state transition is delegated to {@link PaymentStatusApplier}, keeping it
 * idempotent and identical to the webhook path.
 */
@Service
public class PaymentReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(PaymentReconciliationService.class);

    private final OrderRepository orderRepository;
    private final OrganizationRepository organizationRepository;
    private final MercadoPagoCredentialService credentialService;
    private final PaymentGatewayRegistry gatewayRegistry;
    private final PaymentStatusApplier statusApplier;

    public PaymentReconciliationService(OrderRepository orderRepository,
                                        OrganizationRepository organizationRepository,
                                        MercadoPagoCredentialService credentialService,
                                        PaymentGatewayRegistry gatewayRegistry,
                                        PaymentStatusApplier statusApplier) {
        this.orderRepository = orderRepository;
        this.organizationRepository = organizationRepository;
        this.credentialService = credentialService;
        this.gatewayRegistry = gatewayRegistry;
        this.statusApplier = statusApplier;
    }

    /**
     * Reconciles pending orders not updated for at least {@code minAgeSeconds}
     * plus recently expired/cancelled orders that may have been paid late.
     *
     * @return number of orders whose payment status was processed/applied
     */
    public int reconcile(int minAgeSeconds, int lateWindowSeconds, int batchSize) {
        Instant pendingCutoff = Instant.now().minusSeconds(Math.max(0, minAgeSeconds));
        Instant lateSince = Instant.now().minusSeconds(Math.max(0, lateWindowSeconds));
        List<Order> candidates = orderRepository.findReconcilable(pendingCutoff, lateSince,
                PageRequest.of(0, Math.max(1, batchSize)));
        int processed = 0;
        for (Order order : candidates) {
            try {
                PaymentGatewayPort gateway = gatewayRegistry.resolve(order.getGateway());
                String organizerToken = organizerToken(order);
                GatewayPayment payment = gateway.fetchPayment(order.getGatewayPaymentId(), organizerToken);
                if (statusApplier.apply(order, payment) == WebhookOutcome.PROCESSED) {
                    processed++;
                }
            } catch (RuntimeException exception) {
                log.warn("Falha ao reconciliar pedido {}: {}", order.getId(), exception.getMessage());
            }
        }
        return processed;
    }

    private String organizerToken(Order order) {
        Organization organization = organizationRepository.findById(order.getOrganizationId()).orElse(null);
        if (organization == null) {
            return null;
        }
        return credentialService.accessToken(organization);
    }
}
