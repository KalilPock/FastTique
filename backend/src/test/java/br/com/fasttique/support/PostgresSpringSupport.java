package br.com.fasttique.support;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.auth.repository.UserRepository;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.EventStatus;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.catalog.repository.TicketLotRepository;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.repository.OrderRepository;
import br.com.fasttique.sales.service.ReservationCommand;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Boots the real Spring context against the shared PostgreSQL 16 container.
 * Flyway runs the same V1–V3 migrations used in production, so guards, views and
 * constraints are exercised by the US1 integration tests.
 */
@SpringBootTest(properties = {
        "app.payment.mode=mock",
        "app.sales.expiration-interval-ms=3600000",
        "app.sales.reconciliation-enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
public abstract class PostgresSpringSupport extends PostgresContainerSupport {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", PostgresContainerSupport::jdbcUrl);
        registry.add("spring.datasource.username", PostgresContainerSupport::username);
        registry.add("spring.datasource.password", PostgresContainerSupport::password);
        registry.add("app.security.jwt-secret", () -> "test-only-jwt-secret-change-me-at-least-32-bytes");
        registry.add("app.crypto.credential-key", () -> "test-only-credential-key-change-me");
    }

    @Autowired
    protected OrganizationRepository organizations;

    @Autowired
    protected EventRepository events;

    @Autowired
    protected TicketLotRepository lots;

    @Autowired
    protected OrderRepository orders;

    @Autowired
    protected TicketRepository tickets;

    @Autowired
    protected UserRepository users;

    protected User newUser(Organization organization, String displayName, UserRole role) {
        User user = new User();
        user.setOrganizationId(organization.getId());
        user.setEmail(Fixtures.email());
        user.setPasswordHash("$2a$10$test-test-test-test-test-test-test-test-test");
        user.setDisplayName(displayName);
        user.setRole(role);
        user.setActive(true);
        return users.save(user);
    }

    protected Organization newOrganization(GatewayProvider gateway) {
        Organization organization = new Organization();
        organization.setName("Organização " + Fixtures.uuid().substring(0, 8));
        organization.setContactEmail(Fixtures.email());
        organization.setGateway(gateway);
        organization.setActive(true);
        return organizations.save(organization);
    }

    protected Event newEvent(Organization organization, Instant salesOpensAt) {
        String slug = "evento-" + UUID.randomUUID().toString().substring(0, 8);
        Event event = new Event();
        event.setOrganizationId(organization.getId());
        event.setSlug(slug);
        event.setTitle("Evento " + slug);
        event.setVenueName("Casa de Shows");
        event.setVenueAddress("Rua das Flores, 100");
        event.setCity("Curitiba");
        event.setStartsAt(Instant.now().plus(10, ChronoUnit.DAYS));
        event.setTimezone("America/Sao_Paulo");
        event.setLineup(JsonNodeFactory.instance.arrayNode());
        event.setStatus(EventStatus.PUBLISHED);
        event.setSalesOpensAt(salesOpensAt);
        event.setMaxTicketsPerOrder((short) 6);
        event.setHoldSeconds(600);
        return events.save(event);
    }

    protected TicketLot newLot(Event event, String name, short sequence, int priceCents,
                               int capacity, int availableStock, Instant endsAt) {
        TicketLot lot = new TicketLot();
        lot.setOrganizationId(event.getOrganizationId());
        lot.setEventId(event.getId());
        lot.setName(name);
        lot.setSequenceOrder(sequence);
        lot.setPriceCents(priceCents);
        lot.setCapacity(capacity);
        lot.setAvailableStock(availableStock);
        lot.setEndsAt(endsAt);
        return lots.save(lot);
    }

    protected Ticket newTicket(Event event, String holderName, String cpf,
                               TicketCategory category, IssuanceMode mode, String qrToken) {
        Ticket ticket = new Ticket();
        ticket.setOrganizationId(event.getOrganizationId());
        ticket.setEventId(event.getId());
        ticket.setTicketIndex((short) 1);
        ticket.setCategory(category);
        ticket.setIssuanceMode(mode);
        ticket.setHolderName(holderName);
        ticket.setHolderCpf(cpf);
        ticket.setQrToken(qrToken);
        ticket.setStatus(TicketStatus.VALID);
        return tickets.save(ticket);
    }

    protected ReservationCommand command(Event event, int quantity) {
        return command(event, quantity, UUID.randomUUID());
    }

    protected ReservationCommand command(Event event, int quantity, UUID idempotencyKey) {
        return new ReservationCommand(event.getSlug(), idempotencyKey, quantity,
                "Maria da Silva", Fixtures.email(), Fixtures.cpf());
    }
}
