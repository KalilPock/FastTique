package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Best-effort cancellation of the gateway charge when an unpaid reservation
 * expires. A failure here must never prevent the stock from being released.
 */
@Service
@ConditionalOnProperty(name = "app.payment.mode", havingValue = "mercadopago")
public class MercadoPagoExpirationCancellationService {

    private static final Logger log = LoggerFactory.getLogger(MercadoPagoExpirationCancellationService.class);

    private final OrganizationRepository organizationRepository;
    private final MercadoPagoCredentialService credentialService;
    private final MercadoPagoGateway gateway;

    public MercadoPagoExpirationCancellationService(OrganizationRepository organizationRepository,
                                                    MercadoPagoCredentialService credentialService,
                                                    MercadoPagoGateway gateway) {
        this.organizationRepository = organizationRepository;
        this.credentialService = credentialService;
        this.gateway = gateway;
    }

    public void cancel(Order order) {
        if (order.getGateway() != GatewayProvider.MERCADO_PAGO
                || !StringUtils.hasText(order.getGatewayPaymentId())
                || order.getOrganizationId() == null) {
            return;
        }
        try {
            Organization organization = organizationRepository.findById(order.getOrganizationId()).orElse(null);
            if (organization == null) {
                return;
            }
            String accessToken = credentialService.accessToken(organization);
            if (!StringUtils.hasText(accessToken)) {
                return;
            }
            gateway.cancelPayment(order.getGatewayPaymentId(), accessToken);
            log.info("Pagamento {} cancelado no Mercado Pago após expirar o pedido {}",
                    order.getGatewayPaymentId(), order.getId());
        } catch (RuntimeException exception) {
            log.warn("Falha ao cancelar pagamento {} do pedido {}: {}",
                    order.getGatewayPaymentId(), order.getId(), exception.getMessage());
        }
    }
}
