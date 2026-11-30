package br.com.fasttique.sales;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.OrderStatus;
import br.com.fasttique.sales.service.ReservationService;
import br.com.fasttique.support.PostgresSpringSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * T045: N concurrent buyers fight for the last ticket. The pessimistic lock on
 * every lot of the event must allow exactly one winner and never drive stock
 * below zero.
 */
class LastTicketConcurrencyIT extends PostgresSpringSupport {

    @Autowired
    private ReservationService reservationService;

    @Test
    void exactlyOneBuyerGetsTheLastTicket() throws Exception {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        TicketLot lot = newLot(event, "Último ingresso", (short) 1, 5000, 1, 1, null);

        int buyers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        CountDownLatch ready = new CountDownLatch(buyers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        try {
            for (int i = 0; i < buyers; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        reservationService.reserve(command(event, 1));
                        return true;
                    } catch (RuntimeException exception) {
                        return false;
                    }
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            start.countDown();

            int successes = 0;
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    successes++;
                }
            }

            assertEquals(1, successes);
            assertEquals(0, lots.findById(lot.getId()).orElseThrow().getAvailableStock());
            assertEquals(1, orders.findByEventIdAndStatus(event.getId(), OrderStatus.PENDING_PAYMENT).size());
        } finally {
            pool.shutdownNow();
        }
    }
}
