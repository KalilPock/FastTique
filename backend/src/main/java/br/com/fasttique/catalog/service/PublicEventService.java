package br.com.fasttique.catalog.service;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.EventStatus;
import br.com.fasttique.catalog.domain.LotStatus;
import br.com.fasttique.catalog.domain.TicketLot;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.catalog.repository.TicketLotRepository;
import br.com.fasttique.common.error.DomainException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Public event catalog with calculated lot status (data-model.md §3.12 / §5).
 * Lot turnover is never stored: the first lot with stock and an unexpired
 * deadline is ACTIVE, previous ones SOLD_OUT and later ones UPCOMING.
 */
@Service
public class PublicEventService {

    private final EventRepository eventRepository;
    private final TicketLotRepository ticketLotRepository;

    public PublicEventService(EventRepository eventRepository,
                              TicketLotRepository ticketLotRepository) {
        this.eventRepository = eventRepository;
        this.ticketLotRepository = ticketLotRepository;
    }

    public PublicEventResponse findBySlug(String slug) {
        Event event = eventRepository.findBySlugAndStatus(slug, EventStatus.PUBLISHED)
                .orElseThrow(DomainException::eventNotFound);
        List<TicketLot> lots = ticketLotRepository.findByEventIdOrderBySequenceOrderAsc(event.getId());

        Instant now = Instant.now();
        boolean salesOpen = event.getSalesOpensAt() == null || !now.isBefore(event.getSalesOpensAt());
        boolean activeAssigned = false;
        List<LotView> views = new ArrayList<>(lots.size());
        for (TicketLot lot : lots) {
            LotStatus status;
            boolean expired = lot.getEndsAt() != null && !lot.getEndsAt().isAfter(now);
            if (!salesOpen) {
                status = LotStatus.UPCOMING;
            } else if (lot.getAvailableStock() == 0 || expired) {
                status = LotStatus.SOLD_OUT;
            } else if (!activeAssigned) {
                status = LotStatus.ACTIVE;
                activeAssigned = true;
            } else {
                status = LotStatus.UPCOMING;
            }
            Integer available = status == LotStatus.ACTIVE ? lot.getAvailableStock() : null;
            views.add(new LotView(lot.getId(), lot.getName(), lot.getSequenceOrder(),
                    lot.getPriceCents(), status, lot.getEndsAt(), available));
        }

        return new PublicEventResponse(event.getId(), event.getSlug(), event.getTitle(),
                event.getDescription(), event.getBannerUrl(),
                new VenueView(event.getVenueName(), event.getVenueAddress(), event.getCity()),
                event.getStartsAt(), event.getDoorsOpenAt(), event.getTimezone(), event.getLineup(),
                event.getSalesOpensAt(), event.getMaxTicketsPerOrder(), views, now);
    }

    public record PublicEventResponse(
            UUID id,
            String slug,
            String title,
            String description,
            String bannerUrl,
            VenueView venue,
            Instant startsAt,
            Instant doorsOpenAt,
            String timezone,
            JsonNode lineup,
            Instant salesOpensAt,
            Short maxTicketsPerOrder,
            List<LotView> lots,
            Instant serverTime) {
    }

    public record VenueView(String name, String address, String city) {
    }

    public record LotView(
            UUID id,
            String name,
            Short sequenceOrder,
            Integer priceCents,
            LotStatus status,
            Instant endsAt,
            Integer available) {
    }
}
