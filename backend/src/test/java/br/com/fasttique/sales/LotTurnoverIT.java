package br.com.fasttique.sales;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.service.ReservationService;
import br.com.fasttique.support.PostgresSpringSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * T046: turnover by stock exhaustion and by {@code ends_at}; the selected lot
 * price is the one frozen on the order.
 */
class LotTurnoverIT extends PostgresSpringSupport {

    @Autowired
    private ReservationService reservationService;

    @Test
    void movesToNextLotWhenStockRunsOut() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot first = newLot(event, "Lote 1", (short) 1, 1000, 1, 1, null);
        TicketLot second = newLot(event, "Lote 2", (short) 2, 2000, 5, 5, null);

        Order firstOrder = reservationService.reserve(command(event, 1)).order();
        Order secondOrder = reservationService.reserve(command(event, 1)).order();

        assertEquals(first.getId(), firstOrder.getTicketLotId());
        assertEquals(1000, firstOrder.getUnitPriceCents());
        assertEquals(second.getId(), secondOrder.getTicketLotId());
        assertEquals(2000, secondOrder.getUnitPriceCents());
        assertEquals(0, lots.findById(first.getId()).orElseThrow().getAvailableStock());
        assertEquals(4, lots.findById(second.getId()).orElseThrow().getAvailableStock());
    }

    @Test
    void skipsLotWhoseDeadlineHasPassed() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote encerrado", (short) 1, 1500, 5, 5,
                Instant.now().minus(1, ChronoUnit.MINUTES));
        TicketLot open = newLot(event, "Lote atual", (short) 2, 2500, 5, 5, null);

        Order order = reservationService.reserve(command(event, 1)).order();

        assertEquals(open.getId(), order.getTicketLotId());
        assertEquals(2500, order.getUnitPriceCents());
    }
}
