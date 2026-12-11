package br.com.fasttique.checkin.repository;

import br.com.fasttique.checkin.domain.CheckInAttempt;
import br.com.fasttique.checkin.domain.CheckInResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CheckInAttemptRepository extends JpaRepository<CheckInAttempt, Long> {

    boolean existsByDeviceIdAndClientEventId(String deviceId, UUID clientEventId);

    Optional<CheckInAttempt> findByDeviceIdAndClientEventId(String deviceId, UUID clientEventId);

    Optional<CheckInAttempt> findByIdAndEventId(Long id, UUID eventId);

    List<CheckInAttempt> findByEventIdOrderByReceivedAtDesc(UUID eventId);

    List<CheckInAttempt> findByEventIdAndResultInOrderByReceivedAtDesc(UUID eventId, List<CheckInResult> results);

    /**
     * Inserts an attempt without failing on the {@code (device_id, client_event_id)}
     * unique race. Returns {@code 0} when a concurrent delivery already stored the
     * same client event, so the caller can replay instead of returning 500.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            insert into checkin_attempts
                (organization_id, event_id, ticket_id, qr_token_presented, operator_user_id,
                 device_id, client_event_id, source, result, locally_validated, scanned_at)
            values
                (:organizationId, :eventId, :ticketId, :qrTokenPresented, :operatorUserId,
                 :deviceId, :clientEventId, :source, :result, :locallyValidated, :scannedAt)
            on conflict (device_id, client_event_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("organizationId") UUID organizationId,
                       @Param("eventId") UUID eventId,
                       @Param("ticketId") UUID ticketId,
                       @Param("qrTokenPresented") String qrTokenPresented,
                       @Param("operatorUserId") UUID operatorUserId,
                       @Param("deviceId") String deviceId,
                       @Param("clientEventId") UUID clientEventId,
                       @Param("source") String source,
                       @Param("result") String result,
                       @Param("locallyValidated") boolean locallyValidated,
                       @Param("scannedAt") Instant scannedAt);
}
