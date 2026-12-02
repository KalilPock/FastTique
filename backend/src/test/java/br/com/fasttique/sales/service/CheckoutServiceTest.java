package br.com.fasttique.sales.service;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.mercadopago.MercadoPagoCredentialService;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.payment.port.PaymentGatewayPort;
import br.com.fasttique.payment.port.PaymentGatewayRegistry;
import br.com.fasttique.sales.domain.Order;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CheckoutServiceTest {

    @Test
    void gatewayTimeoutLeavesOrderPendingWithoutCompensation() {
        ReservationService reservationService = mock(ReservationService.class);
        OrganizationRepository organizationRepository = mock(OrganizationRepository.class);
        PaymentGatewayRegistry registry = mock(PaymentGatewayRegistry.class);
        PaymentGatewayPort gateway = mock(PaymentGatewayPort.class);
        OrderSettlementService settlementService = mock(OrderSettlementService.class);
        OrderCompensationService compensationService = mock(OrderCompensationService.class);
        MercadoPagoCredentialService credentialService = mock(MercadoPagoCredentialService.class);

        UUID orderId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        Organization organization = new Organization();
        organization.setId(organizationId);
        Order order = new Order();
        order.setId(orderId);
        order.setOrganizationId(organizationId);
        order.setGateway(GatewayProvider.MERCADO_PAGO);
        order.setExpiresAt(Instant.now().plusSeconds(600));
        order.setTotalChargedCents(10000);
        order.setPlatformFeeCents(500);

        when(reservationService.reserve(any())).thenReturn(
                new ReservationResult(order, "Lote 1", false));
        when(organizationRepository.findById(organizationId)).thenReturn(Optional.of(organization));
        when(credentialService.accessToken(organization)).thenReturn("access-token");
        when(registry.resolve(GatewayProvider.MERCADO_PAGO)).thenReturn(gateway);
        when(gateway.createPixCharge(any())).thenThrow(new ResourceAccessException("timeout"));

        CheckoutService service = new CheckoutService(reservationService, organizationRepository,
                registry, settlementService, compensationService, credentialService,
                "https://api.fasttique.test/webhooks/mercadopago");

        DomainException exception = assertThrows(DomainException.class,
                () -> service.checkout(new ReservationCommand(
                        "event", UUID.randomUUID(), 1,
                        "Maria da Silva", "maria@example.com", "12345678909")));

        assertEquals(DomainErrorCode.GATEWAY_UNAVAILABLE, exception.code());
        verify(compensationService, never()).cancelAndRelease(any());
    }
}
