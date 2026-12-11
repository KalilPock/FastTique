package br.com.fasttique.checkin;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.checkin.service.CheckInService;
import br.com.fasttique.checkin.repository.CheckInAttemptRepository;
import br.com.fasttique.common.tenant.TenantContext;
import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.support.PostgresSpringSupport;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T106/T128: two devices reading the same QR yield exactly one ADMITTED and one
 * ALREADY_USED carrying the first timestamp/operator; the online scan p95 stays
 * below the 300 ms SLA.
 */
class CheckInAtomicityIT extends PostgresSpringSupport {

    @Autowired
    private CheckInService checkInService;

    @Autowired
    private TenantContext tenantContext;

    @Autowired
    private CheckInAttemptRepository checkInAttemptRepository;

    @AfterEach
    void clearTenant() {
        tenantContext.clear();
    }

    @Test
    void twoDevicesOnTheSameQrOnlyAdmitOne() throws Exception {
        Fixture fixture = fixture();
        Ticket ticket = newTicket(fixture.event(), "Maria da Silva", "12345678909",
                TicketCategory.COURTESY, IssuanceMode.QR, TokenGenerator.newUuid());
        UUID organizationId = fixture.event().getOrganizationId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CheckInService.ScanOutcome>> futures = new ArrayList<>();

        try {
            futures.add(pool.submit(scanTask(organizationId, fixture.operatorOne(), "portaria-1",
                    fixture.event().getId(), ticket.getQrToken(), ready, start)));
            futures.add(pool.submit(scanTask(organizationId, fixture.operatorTwo(), "portaria-2",
                    fixture.event().getId(), ticket.getQrToken(), ready, start)));

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            List<CheckInService.ScanOutcome> outcomes = new ArrayList<>();
            for (Future<CheckInService.ScanOutcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }

            long admitted = outcomes.stream().filter(o -> "ADMITTED".equals(o.result())).count();
            long alreadyUsed = outcomes.stream().filter(o -> "ALREADY_USED".equals(o.result())).count();
            assertEquals(1, admitted);
            assertEquals(1, alreadyUsed);

            CheckInService.ScanOutcome blocked = outcomes.stream()
                    .filter(o -> "ALREADY_USED".equals(o.result()))
                    .findFirst().orElseThrow();
            assertNotNull(blocked.firstCheckIn());
            assertNotNull(blocked.firstCheckIn().at());
            assertNotNull(blocked.firstCheckIn().operatorName());

            Ticket stored = tickets.findById(ticket.getId()).orElseThrow();
            assertEquals(TicketStatus.CHECKED_IN, stored.getStatus());
            assertNotNull(stored.getCheckedInBy());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentSameClientEventIsIdempotentWithoutServerError() throws Exception {
        Fixture fixture = fixture();
        Ticket ticket = newTicket(fixture.event(), "Maria da Silva", "12345678909",
                TicketCategory.COURTESY, IssuanceMode.QR, TokenGenerator.newUuid());
        UUID organizationId = fixture.event().getOrganizationId();
        UUID clientEventId = UUID.randomUUID();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CheckInService.ScanOutcome>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < 2; index++) {
                futures.add(pool.submit(() -> {
                    tenantContext.setOrganizationId(organizationId);
                    try {
                        ready.countDown();
                        start.await(10, TimeUnit.SECONDS);
                        return checkInService.scan(fixture.event().getId(),
                                fixture.operatorOne().getId(), "portaria-1", clientEventId, ticket.getQrToken());
                    } finally {
                        tenantContext.clear();
                    }
                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            List<CheckInService.ScanOutcome> outcomes = new ArrayList<>();
            for (Future<CheckInService.ScanOutcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }

            assertTrue(outcomes.stream().allMatch(o -> "ADMITTED".equals(o.result())));
            assertEquals(1, outcomes.stream().filter(o -> !o.replayed()).count());
            assertEquals(1, checkInAttemptRepository
                    .findByDeviceIdAndClientEventId("portaria-1", clientEventId)
                    .map(attempt -> 1).orElse(0));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void scanLatencyP95IsBelow300Milliseconds() {
        Fixture fixture = fixture();
        List<Ticket> created = new ArrayList<>();
        for (int index = 0; index < 60; index++) {
            created.add(newTicket(fixture.event(), "Pessoa " + index, null,
                    TicketCategory.COURTESY, IssuanceMode.QR, TokenGenerator.newUuid()));
        }

        List<Long> durations = new ArrayList<>();
        for (Ticket ticket : created) {
            long start = System.nanoTime();
            CheckInService.ScanOutcome outcome = checkInService.scan(fixture.event().getId(),
                    fixture.operatorOne().getId(), "portaria-1", UUID.randomUUID(), ticket.getQrToken());
            durations.add((System.nanoTime() - start) / 1_000_000);
            assertEquals("ADMITTED", outcome.result());
        }

        Collections.sort(durations);
        long p95 = durations.get((int) Math.ceil(durations.size() * 0.95) - 1);
        assertTrue(p95 < 300, "p95 do check-in online foi " + p95 + " ms");
    }

    private Callable<CheckInService.ScanOutcome> scanTask(UUID organizationId, User operator, String deviceId,
                                                          UUID eventId, String qrToken,
                                                          CountDownLatch ready, CountDownLatch start) {
        return () -> {
            tenantContext.setOrganizationId(organizationId);
            try {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return checkInService.scan(eventId, operator.getId(), deviceId,
                        UUID.randomUUID(), qrToken);
            } finally {
                tenantContext.clear();
            }
        };
    }

    private Fixture fixture() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        User operatorOne = newUser(organization, "Maria (Portaria 1)", UserRole.DOOR_OPERATOR);
        User operatorTwo = newUser(organization, "Carlos (Portaria 2)", UserRole.DOOR_OPERATOR);
        return new Fixture(event, operatorOne, operatorTwo);
    }

    private record Fixture(Event event, User operatorOne, User operatorTwo) {
    }
}
