package br.com.fasttique.ticketing.repository;

import br.com.fasttique.checkin.domain.CheckInSource;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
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

    List<Ticket> findByEventIdAndStatus(UUID eventId, TicketStatus status);

    long countByOrderId(UUID orderId);

    long countByEventIdAndStatus(UUID eventId, TicketStatus status);

    /**
     * Atomic check-in by QR token (data-model §4.4). The {@code status = VALID}
     * predicate makes exactly one of two concurrent devices win the race.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ticket t
               set t.status = :checkedIn,
                   t.checkedInAt = :checkedInAt,
                   t.checkedInBy = :operatorId,
                   t.checkedInDevice = :deviceId,
                   t.checkinSource = :source
             where t.eventId = :eventId
               and t.qrToken = :qrToken
               and t.status = :valid
            """)
    int checkInByQrToken(@Param("eventId") UUID eventId,
                         @Param("qrToken") String qrToken,
                         @Param("operatorId") UUID operatorId,
                         @Param("deviceId") String deviceId,
                         @Param("source") CheckInSource source,
                         @Param("checkedInAt") Instant checkedInAt,
                         @Param("valid") TicketStatus valid,
                         @Param("checkedIn") TicketStatus checkedIn);

    /** Atomic check-in by ticket id for the manual search flow (data-model §4.4). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ticket t
               set t.status = :checkedIn,
                   t.checkedInAt = :checkedInAt,
                   t.checkedInBy = :operatorId,
                   t.checkedInDevice = :deviceId,
                   t.checkinSource = :source
             where t.eventId = :eventId
               and t.id = :ticketId
               and t.status = :valid
            """)
    int checkInById(@Param("eventId") UUID eventId,
                    @Param("ticketId") UUID ticketId,
                    @Param("operatorId") UUID operatorId,
                    @Param("deviceId") String deviceId,
                    @Param("source") CheckInSource source,
                    @Param("checkedInAt") Instant checkedInAt,
                    @Param("valid") TicketStatus valid,
                    @Param("checkedIn") TicketStatus checkedIn);
}
