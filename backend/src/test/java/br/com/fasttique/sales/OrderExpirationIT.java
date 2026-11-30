package br.com.fasttique.sales;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.OrderExpirationJob;
import br.com.fasttique.sales.service.OrderExpirationService;
import br.com.fasttique.sales.service.ReservationService;
import br.com.fasttique.support.PostgresSpringSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T047: an unpaid reservation expires and returns its stock exactly once.
 */
class OrderExpirationIT extends PostgresSpringSupport {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private OrderExpirationService expirationService;

    @Autowired
    private OrderExpirationJob expirationJob;

    @Test
    void expiredOrderReturnsStockAndIsIdempotent() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote", (short) 1, 1500, 2, 2, null);

        Order order = reservationService.reserve(command(event, 2)).order();
        assertEquals(0, lots.findById(lot.getId()).orElseThrow().getAvailableStock());

        order.setExpiresAt(Instant.now().minus(1, ChronoUnit.SECONDS));
        orders.saveAndFlush(order);

        assertTrue(expirationService.expire(order.getId()));

        Order expired = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.EXPIRED, expired.getStatus());
        assertNotNull(expired.getExpiredAt());
        assertEquals(2, lots.findById(lot.getId()).orElseThrow().getAvailableStock());

        assertFalse(expirationService.expire(order.getId()));
        assertEquals(2, lots.findById(lot.getId()).orElseThrow().getAvailableStock());
    }

    @Test
    void scheduledJobFindsExpiredPendingOrders() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Lote job", (short) 1, 3000, 1, 1, null);

        Order order = reservationService.reserve(command(event, 1)).order();
        order.setExpiresAt(Instant.now().minus(1, ChronoUnit.MINUTES));
        orders.saveAndFlush(order);

        expirationJob.expirePendingOrders();

        assertEquals(OrderStatus.EXPIRED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(1, lots.findById(lot.getId()).orElseThrow().getAvailableStock());
    }
}
