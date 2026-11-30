package br.com.fasttique.catalog.repository;

import br.com.fasttique.catalog.domain.TicketLot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface TicketLotRepository extends JpaRepository<TicketLot, UUID> {

    @Query("select l from TicketLot l where l.eventId = :eventId order by l.sequenceOrder asc")
    List<TicketLot> findByEventIdOrderBySequenceOrderAsc(@Param("eventId") UUID eventId);

    /**
     * Locks every lot of an event in deterministic {@code sequence_order} order.
     * Acts as a per-event mutex for reservation/expiration: no external HTTP may
     * happen while this lock is held (plan.md D9).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from TicketLot l where l.eventId = :eventId order by l.sequenceOrder asc")
    List<TicketLot> lockAllByEventId(@Param("eventId") UUID eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from TicketLot l where l.id = :id")
    java.util.Optional<TicketLot> lockById(@Param("id") UUID id);
}
