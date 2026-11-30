package br.com.fasttique.db;

import br.com.fasttique.support.PostgresContainerSupport;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Blocking gate (Constitution Principle III): tenant isolation is enforced by
 * composite foreign keys and every query is scoped by {@code organization_id}.
 * A row from one tenant can never point at an event of another tenant.
 */
class TenantIsolationIT extends PostgresContainerSupport {

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(jdbcUrl());
        dataSource.setUsername(username());
        dataSource.setPassword(password());

        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();

        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void crossTenantTicketLotIsRejectedByCompositeForeignKey() {
        UUID organizationA = insertOrganization("Org A");
        UUID organizationB = insertOrganization("Org B");
        UUID eventA = insertEvent(organizationA, "tenant-a-" + shortId());

        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("""
                        insert into ticket_lots
                            (organization_id, event_id, name, sequence_order, price_cents, capacity, available_stock)
                        values (?, ?, 'Cross tenant', 1, 1500, 10, 10)
                        """, organizationB, eventA));
    }

    @Test
    void crossTenantOrderIsRejectedByCompositeForeignKey() {
        UUID organizationA = insertOrganization("Org A");
        UUID organizationB = insertOrganization("Org B");
        UUID eventA = insertEvent(organizationA, "tenant-a-" + shortId());
        UUID lotA = insertLot(organizationA, eventA);

        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("""
                        insert into orders
                            (organization_id, event_id, ticket_lot_id, access_token, idempotency_key,
                             buyer_name, buyer_email, buyer_cpf, quantity, unit_price_cents, subtotal_cents,
                             expires_at, fee_source, fee_mode, fee_percent_bps, fee_fixed_cents, fee_min_cents,
                             fee_pass_to_buyer, platform_fee_cents, total_charged_cents, gateway)
                        values (?, ?, ?, ?, ?, 'Maria', 'maria@exemplo.com', '12345678909', 1, 1500, 1500,
                                now() + interval '10 minutes', 'GLOBAL', 'PERCENT', 500, 0, 0,
                                false, 75, 1500, 'MERCADO_PAGO')
                        """, organizationB, eventA, lotA, UUID.randomUUID().toString(), UUID.randomUUID()));
    }

    @Test
    void tenantScopedQueriesNeverCrossOrganization() {
        UUID organizationA = insertOrganization("Org A");
        UUID organizationB = insertOrganization("Org B");
        UUID eventA = insertEvent(organizationA, "tenant-a-" + shortId());
        insertEvent(organizationB, "tenant-b-" + shortId());

        Integer eventsOfA = jdbc.queryForObject(
                "select count(*) from events where organization_id = ?", Integer.class, organizationA);
        Integer eventsOfB = jdbc.queryForObject(
                "select count(*) from events where organization_id = ?", Integer.class, organizationB);

        assertEquals(1, eventsOfA);
        assertEquals(1, eventsOfB);

        Integer foreignLookup = jdbc.queryForObject(
                "select count(*) from events where id = ? and organization_id = ?",
                Integer.class, eventA, organizationB);
        assertEquals(0, foreignLookup);
    }

    private UUID insertOrganization(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name, contact_email) values (?, ?, ?)",
                id, name + " " + shortId(), "org-" + shortId() + "@exemplo.com");
        return id;
    }

    private UUID insertEvent(UUID organizationId, String slug) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                        insert into events (id, organization_id, slug, title, venue_name, starts_at, status)
                        values (?, ?, ?, ?, 'Local de teste', ?, 'PUBLISHED')
                        """,
                id, organizationId, slug, "Evento " + slug, java.sql.Timestamp.from(Instant.now()));
        return id;
    }

    private UUID insertLot(UUID organizationId, UUID eventId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                        insert into ticket_lots
                            (id, organization_id, event_id, name, sequence_order, price_cents, capacity, available_stock)
                        values (?, ?, ?, 'Lote', 1, 1500, 10, 10)
                        """,
                id, organizationId, eventId);
        return id;
    }

    private String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
