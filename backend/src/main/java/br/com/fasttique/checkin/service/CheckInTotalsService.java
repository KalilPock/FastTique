package br.com.fasttique.checkin.service;

import br.com.fasttique.checkin.repository.DoorSaleEntryRepository;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Consolidated entry counters used by the door PWA (contracts §7.6):
 * check-ins + door sales = the number that must match the wristbands handed out.
 */
@Service
public class CheckInTotalsService {

    private final TicketRepository ticketRepository;
    private final DoorSaleEntryRepository doorSaleEntryRepository;

    public CheckInTotalsService(TicketRepository ticketRepository,
                                DoorSaleEntryRepository doorSaleEntryRepository) {
        this.ticketRepository = ticketRepository;
        this.doorSaleEntryRepository = doorSaleEntryRepository;
    }

    public Totals totals(UUID eventId) {
        long checkedInTickets = ticketRepository.countByEventIdAndStatus(eventId, TicketStatus.CHECKED_IN);
        long doorSales = doorSaleEntryRepository.sumDeltaByEventId(eventId);
        return new Totals(checkedInTickets, doorSales, checkedInTickets + doorSales);
    }

    public Map<String, Long> checkedInByCategory(UUID eventId) {
        List<Ticket> checkedIn = ticketRepository.findByEventIdAndStatus(eventId, TicketStatus.CHECKED_IN);
        Map<String, Long> counts = new LinkedHashMap<>();
        for (TicketCategory category : TicketCategory.values()) {
            counts.put(category.name(), 0L);
        }
        for (Ticket ticket : checkedIn) {
            counts.merge(ticket.getCategory().name(), 1L, Long::sum);
        }
        return counts;
    }

    public record Totals(long checkedInTickets, long doorSales, long totalEntries) {
    }
}
