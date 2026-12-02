package br.com.fasttique.sales.service;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.port.CreatePixChargeCommand;
import br.com.fasttique.payment.port.PaymentGatewayRegistry;
import br.com.fasttique.payment.port.PixCharge;
import br.com.fasttique.payment.mercadopago.MercadoPagoCredentialService;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;

/**
 * Orchestrates the checkout: reserve stock in a short transaction, then create
 * the Pix charge <em>outside</em> any transaction holding a lock, persist the
 * charge and compensate on gateway failure (plan.md D9, contracts §3.2).
 */
@Service
public class CheckoutService {

    private final ReservationService reservationService;
    private final OrganizationRepository organizationRepository;
    private final PaymentGatewayRegistry gatewayRegistry;
    private final OrderSettlementService settlementService;
    private final OrderCompensationService compensationService;
    private final MercadoPagoCredentialService credentialService;
    private final String notificationUrl;

    public CheckoutService(ReservationService reservationService,
                           OrganizationRepository organizationRepository,
                           PaymentGatewayRegistry gatewayRegistry,
                           OrderSettlementService settlementService,
                           OrderCompensationService compensationService,
                           MercadoPagoCredentialService credentialService,
                           @Value("${app.mercado-pago.notification-url:}") String notificationUrl) {
        this.reservationService = reservationService;
        this.organizationRepository = organizationRepository;
        this.gatewayRegistry = gatewayRegistry;
        this.settlementService = settlementService;
        this.compensationService = compensationService;
        this.credentialService = credentialService;
        this.notificationUrl = notificationUrl;
    }

    public CheckoutResult checkout(ReservationCommand command) {
        ReservationResult reservation = reservationService.reserve(command);
        Order order = reservation.order();

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT || order.getPixCopyPaste() != null) {
            return new CheckoutResult(order, reservation.lotName(), reservation.replayed());
        }

        Organization organization = organizationRepository.findById(order.getOrganizationId())
                .orElseThrow(DomainException::eventNotFound);

        CreatePixChargeCommand chargeCommand = new CreatePixChargeCommand(
                order.getId(),
                order.getOrganizationId(),
                order.getGateway(),
                order.getTotalChargedCents(),
                order.getPlatformFeeCents(),
                order.getExpiresAt(),
                "Ingresso FastTique - pedido " + order.getId(),
                order.getBuyerName(),
                order.getBuyerEmail(),
                order.getBuyerCpf(),
                notificationUrl,
                credentialService.accessToken(organization));

        PixCharge charge;
        try {
            charge = gatewayRegistry.resolve(order.getGateway()).createPixCharge(chargeCommand);
        } catch (ResourceAccessException exception) {
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "Não foi possível confirmar a cobrança Pix. O pedido segue pendente para reconciliação.");
        } catch (RuntimeException exception) {
            compensationService.cancelAndRelease(order.getId());
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "Não foi possível gerar a cobrança Pix. O estoque foi devolvido.");
        }

        Order updated = settlementService.savePixCharge(order.getId(), charge);
        return new CheckoutResult(updated, reservation.lotName(), reservation.replayed());
    }
}
