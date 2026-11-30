package br.com.fasttique.ticketing.repository;

import br.com.fasttique.ticketing.domain.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    List<Ticket> findByOrderIdOrderByTicketIndexAsc(UUID orderId);

    List<Ticket> findByOrderId(UUID orderId);

    Optional<Ticket> findByAccessToken(String accessToken);

    Optional<Ticket> findByEventIdAndQrToken(UUID eventId, String qrToken);

    Optional<Ticket> findByIdAndEventId(UUID id, UUID eventId);

    List<Ticket> findByEventIdOrderByCreatedAtDesc(UUID eventId);

    long countByOrderId(UUID orderId);
}
