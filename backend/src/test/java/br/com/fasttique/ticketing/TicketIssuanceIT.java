package br.com.fasttique.ticketing;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.payment.port.GatewayProvider;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.sales.service.ReservationService;
import br.com.fasttique.support.PostgresSpringSupport;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import br.com.fasttique.ticketing.service.TicketIssuanceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T068: one ticket per paid unit with sequential {@code ticket_index} and unique
 * {@code qr_token}; re-emission is idempotent and the unique index blocks
 * duplicates.
 */
class TicketIssuanceIT extends PostgresSpringSupport {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private TicketIssuanceService ticketIssuanceService;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void issuesSequentialTicketsWithUniqueQrTokensAndIsIdempotent() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        Order order = reservationService.reserve(command(event, 3)).order();

        List<Ticket> first = ticketIssuanceService.issueForOrder(order);
        assertEquals(3, first.size());
        assertEquals(Set.of((short) 1, (short) 2, (short) 3),
                first.stream().map(Ticket::getTicketIndex).collect(Collectors.toSet()));
        assertEquals(3, first.stream().map(Ticket::getQrToken).distinct().count());
        assertEquals(3, ticketRepository.countByOrderId(order.getId()));

        List<Ticket> second = ticketIssuanceService.issueForOrder(order);
        assertEquals(3, second.size());
        assertEquals(3, ticketRepository.countByOrderId(order.getId()));
        assertEquals(first.stream().map(Ticket::getId).collect(Collectors.toSet()),
                second.stream().map(Ticket::getId).collect(Collectors.toSet()));
    }

    @Test
    void duplicateOrderTicketIndexIsRejectedByUniqueConstraint() {
        Organization organization = newOrganization(GatewayProvider.MERCADO_PAGO);
        Event event = newEvent(organization, Instant.now().minus(1, ChronoUnit.HOURS));
        newLot(event, "Lote", (short) 1, 5000, 5, 5, null);
        Order order = reservationService.reserve(command(event, 1)).order();
        Ticket original = ticketIssuanceService.issueForOrder(order).get(0);

        Ticket duplicate = new Ticket();
        duplicate.setOrganizationId(original.getOrganizationId());
        duplicate.setEventId(original.getEventId());
        duplicate.setOrderId(original.getOrderId());
        duplicate.setTicketIndex(original.getTicketIndex());
        duplicate.setCategory(TicketCategory.PAID);
        duplicate.setIssuanceMode(IssuanceMode.QR);
        duplicate.setHolderName(original.getHolderName());
        duplicate.setHolderCpf(original.getHolderCpf());
        duplicate.setQrToken(TokenGenerator.newUuid());
        duplicate.setStatus(TicketStatus.VALID);

        assertThrows(DataAccessException.class, () -> ticketRepository.saveAndFlush(duplicate));
    }
}
