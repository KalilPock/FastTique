package br.com.fasttique.checkin;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.checkin.service.SnapshotService;
import br.com.fasttique.common.tenant.TenantContext;
import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.support.PostgresSpringSupport;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T109: snapshot exposes SHA-256 token hashes (never raw tokens), masked CPF,
 * LIST_ONLY entries and a stable ETag that enables 304 responses.
 */
class SnapshotServiceIT extends PostgresSpringSupport {

    @Autowired
    private SnapshotService snapshotService;

    @Autowired
    private TenantContext tenantContext;

    @AfterEach
    void clearTenant() {
        tenantContext.clear();
    }

    @Test
    void snapshotHashesTokensMasksCpfAndIncludesListOnly() {
        Fixture fixture = fixture();
        Ticket qr = newTicket(fixture.event(), "Maria da Silva", "12345678909",
                TicketCategory.COURTESY, IssuanceMode.QR, TokenGenerator.newUuid());
        Ticket listOnly = newTicket(fixture.event(), "Ana Backstage", null,
                TicketCategory.VIP, IssuanceMode.LIST_ONLY, TokenGenerator.newUuid());

        SnapshotService.SnapshotEnvelope envelope = snapshotService.build(fixture.event().getId());
        SnapshotService.Snapshot snapshot = envelope.snapshot();

        assertEquals(fixture.event().getId(), snapshot.eventId());
        assertNotNull(envelope.etag());
        assertTrue(envelope.etag().startsWith("W/\""));
        assertEquals(2, snapshot.tickets().size());

        SnapshotService.SnapshotTicket qrView = find(snapshot, qr.getId());
        assertEquals(sha256(qr.getQrToken()), qrView.qrTokenHash());
        assertNotEquals(qr.getQrToken(), qrView.qrTokenHash());
        assertEquals("***.456.789-**", qrView.cpfMasked());

        SnapshotService.SnapshotTicket listView = find(snapshot, listOnly.getId());
        assertEquals(sha256(listOnly.getQrToken()), listView.qrTokenHash());
        assertEquals("VIP", listView.category());
    }

    @Test
    void etagIsStableAndMatchesIfNoneMatch() {
        Fixture fixture = fixture();
        newTicket(fixture.event(), "Maria da Silva", null,
                TicketCategory.COURTESY, IssuanceMode.QR, TokenGenerator.newUuid());

        SnapshotService.SnapshotEnvelope first = snapshotService.build(fixture.event().getId());
        SnapshotService.SnapshotEnvelope second = snapshotService.build(fixture.event().getId());

        assertEquals(first.etag(), second.etag());
        assertTrue(snapshotService.matches(first.etag(), second.etag()));
        assertFalse(snapshotService.matches("W/\"outro\"", second.etag()));
    }

    private SnapshotService.SnapshotTicket find(SnapshotService.Snapshot snapshot, UUID id) {
        return snapshot.tickets().stream()
                .filter(ticket -> ticket.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte current : hash) {
                hex.append(Character.forDigit((current >> 4) & 0xF, 16));
                hex.append(Character.forDigit(current & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private Fixture fixture() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        User operator = newUser(organization, "Maria (Portaria 1)", UserRole.DOOR_OPERATOR);
        return new Fixture(event, operator);
    }

    private record Fixture(Event event, User operator) {
    }
}
