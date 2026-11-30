package br.com.fasttique.organizer;

import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.domain.UserRole;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantContext;
import br.com.fasttique.organizer.service.CourtesyService;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.support.PostgresSpringSupport;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T089: courtesy/VIP issuance supports QR (Magic Link) and LIST_ONLY entries,
 * caps at 50 holders, requires a note for MANUAL and keeps e-mail optional.
 */
class CourtesyServiceIT extends PostgresSpringSupport {

    @Autowired
    private CourtesyService courtesyService;

    @Autowired
    private TenantContext tenantContext;

    @AfterEach
    void clearTenant() {
        tenantContext.clear();
    }

    @Test
    void qrTicketGetsTokenAndMagicLinkWhileListOnlyDoesNot() {
        Fixture fixture = fixture();

        CourtesyService.IssueResult qr = courtesyService.issue(fixture.event().getId(),
                new CourtesyService.IssueCommand(TicketCategory.ARTIST, IssuanceMode.QR, "Banda X",
                        false, List.of(new CourtesyService.Holder(
                                "João Baterista", "12345678909", "joao@exemplo.com"))),
                fixture.operator().getId());

        CourtesyService.Item qrItem = qr.items().get(0);
        assertNotNull(qrItem.magicLink());
        assertFalse(qrItem.emailSent());
        Ticket qrTicket = tickets.findById(qrItem.ticketId()).orElseThrow();
        assertEquals(IssuanceMode.QR, qrTicket.getIssuanceMode());
        assertNotNull(qrTicket.getQrToken());
        assertNotNull(qrTicket.getAccessToken());
        assertEquals("12345678909", qrTicket.getHolderCpf());

        CourtesyService.IssueResult listOnly = courtesyService.issue(fixture.event().getId(),
                new CourtesyService.IssueCommand(TicketCategory.VIP, IssuanceMode.LIST_ONLY,
                        "Lista VIP", false,
                        List.of(new CourtesyService.Holder("Ana Backstage", null, null))),
                fixture.operator().getId());

        CourtesyService.Item listItem = listOnly.items().get(0);
        assertNull(listItem.magicLink());
        Ticket listTicket = tickets.findById(listItem.ticketId()).orElseThrow();
        assertEquals(IssuanceMode.LIST_ONLY, listTicket.getIssuanceMode());
        assertNotNull(listTicket.getQrToken());
        assertNull(listTicket.getAccessToken());
        assertNull(listTicket.getHolderCpf());
    }

    @Test
    void emailIsOptional() {
        Fixture fixture = fixture();

        CourtesyService.IssueResult result = courtesyService.issue(fixture.event().getId(),
                new CourtesyService.IssueCommand(TicketCategory.COURTESY, IssuanceMode.QR, null,
                        true, List.of(new CourtesyService.Holder("Convidado Sem Email", null, null))),
                fixture.operator().getId());

        assertFalse(result.items().get(0).emailSent());
        assertTrue(result.items().get(0).magicLink() != null);
    }

    @Test
    void rejectsMoreThanFiftyHolders() {
        Fixture fixture = fixture();
        List<CourtesyService.Holder> holders = new ArrayList<>();
        for (int index = 0; index < 51; index++) {
            holders.add(new CourtesyService.Holder("Pessoa " + index, null, null));
        }

        DomainException exception = assertThrows(DomainException.class,
                () -> courtesyService.issue(fixture.event().getId(),
                        new CourtesyService.IssueCommand(TicketCategory.COURTESY, IssuanceMode.QR,
                                null, false, holders),
                        fixture.operator().getId()));
        assertEquals(DomainErrorCode.VALIDATION_ERROR, exception.code());
    }

    @Test
    void manualIssuanceRequiresNote() {
        Fixture fixture = fixture();

        DomainException exception = assertThrows(DomainException.class,
                () -> courtesyService.issue(fixture.event().getId(),
                        new CourtesyService.IssueCommand(TicketCategory.MANUAL, IssuanceMode.QR,
                                "  ", false,
                                List.of(new CourtesyService.Holder("Emissão Manual", null, null))),
                        fixture.operator().getId()));
        assertEquals(DomainErrorCode.VALIDATION_ERROR, exception.code());
    }

    private Fixture fixture() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        tenantContext.setOrganizationId(organization.getId());
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        User operator = newUser(organization, "Produtor", UserRole.ORGANIZER);
        return new Fixture(event, operator);
    }

    private record Fixture(Event event, User operator) {
    }
}
