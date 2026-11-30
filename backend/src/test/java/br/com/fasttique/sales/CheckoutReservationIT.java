package br.com.fasttique.sales;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.CheckoutResult;
import br.com.fasttique.sales.service.CheckoutService;
import br.com.fasttique.sales.service.ReservationCommand;
import br.com.fasttique.support.PostgresSpringSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T048: reservation + Pix charge persistence, idempotent replay and gateway
 * failure compensation (502 GATEWAY_UNAVAILABLE returns the stock).
 */
class CheckoutReservationIT extends PostgresSpringSupport {

    @Autowired
    private CheckoutService checkoutService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void checkoutCreatesPendingOrderWithPixAndDecrementsStock() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        ReservationCommand command = command(event, 2);

        CheckoutResult result = checkoutService.checkout(command);

        Order order = result.order();
        assertEquals(OrderStatus.PENDING_PAYMENT, order.getStatus());
        assertNotNull(order.getGatewayPaymentId());
        assertNotNull(order.getPixCopyPaste());
        assertTrue(order.getPixCopyPaste().contains("br.gov.bcb.pix"));
        assertTrue(order.getPixCopyPaste().contains(order.getId().toString()));
        assertEquals(10000, order.getTotalChargedCents());
        assertEquals(10000, order.getSubtotalCents());
        assertEquals(3, lots.findById(lot.getId()).orElseThrow().getAvailableStock());
        assertFalse(result.replayed());
    }

    @Test
    void replayWithSameIdempotencyKeyReturnsSameOrderWithoutNewHold() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote", (short) 1, 4000, 3, 3, null);
        UUID key = UUID.randomUUID();
        ReservationCommand command = command(event, 1, key);

        CheckoutResult first = checkoutService.checkout(command);
        CheckoutResult replay = checkoutService.checkout(command);

        assertEquals(first.order().getId(), replay.order().getId());
        assertTrue(replay.replayed());
        assertEquals(2, lots.findById(lot.getId()).orElseThrow().getAvailableStock());
        assertEquals(1, orders.findByEventIdAndStatus(event.getId(), OrderStatus.PENDING_PAYMENT).size());
    }

    @Test
    void persistedFeeSnapshotIsImmutable() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 3000, 2, 2, null);
        Order order = checkoutService.checkout(command(event, 1)).order();

        DataAccessException exception = assertThrows(DataAccessException.class, () ->
                jdbc.update("update orders set fee_percent_bps = fee_percent_bps + 1 where id = ?",
                        order.getId()));

        assertTrue(exception.getMostSpecificCause().getMessage().contains("imutável"));
    }

    @Test
    void gatewayFailureCancelsOrderAndReturnsStock() {
        Organization organization = newOrganization(GatewayProvider.EFI);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote EFI", (short) 1, 2500, 4, 4, null);

        DomainException exception = assertThrows(DomainException.class,
                () -> checkoutService.checkout(command(event, 1)));

        assertEquals(DomainErrorCode.GATEWAY_UNAVAILABLE, exception.code());
        List<Order> cancelled = orders.findByEventIdAndStatus(event.getId(), OrderStatus.CANCELLED);
        assertEquals(1, cancelled.size());
        assertEquals(4, lots.findById(lot.getId()).orElseThrow().getAvailableStock());
    }
}
