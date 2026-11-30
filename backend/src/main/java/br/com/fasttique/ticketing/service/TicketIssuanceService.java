package br.com.fasttique.ticketing.service;

import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.sales.domain.Order;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Issues one individual QR ticket per paid unit. The QR token is an opaque
 * UUIDv4 (Constitution Principle IV). Idempotency is guaranteed by the unique
 * {@code (order_id, ticket_index)} constraint: a repeated confirmation returns
 * the tickets already issued instead of duplicating them.
 */
@Service
public class TicketIssuanceService {

    private final TicketRepository ticketRepository;

    public TicketIssuanceService(TicketRepository ticketRepository) {
        this.ticketRepository = ticketRepository;
    }

    @Transactional
    public List<Ticket> issueForOrder(Order order) {
        List<Ticket> existing = ticketRepository.findByOrderIdOrderByTicketIndexAsc(order.getId());
        if (!existing.isEmpty()) {
            return existing;
        }

        List<Ticket> tickets = new ArrayList<>(order.getQuantity());
        for (int index = 1; index <= order.getQuantity(); index++) {
            Ticket ticket = new Ticket();
            ticket.setOrganizationId(order.getOrganizationId());
            ticket.setEventId(order.getEventId());
            ticket.setOrderId(order.getId());
            ticket.setTicketIndex((short) index);
            ticket.setCategory(TicketCategory.PAID);
            ticket.setIssuanceMode(IssuanceMode.QR);
            ticket.setHolderName(order.getBuyerName());
            ticket.setHolderCpf(order.getBuyerCpf());
            ticket.setHolderEmail(order.getBuyerEmail());
            ticket.setQrToken(TokenGenerator.newUuid());
            ticket.setStatus(TicketStatus.VALID);
            tickets.add(ticket);
        }
        return ticketRepository.saveAll(tickets);
    }
}
