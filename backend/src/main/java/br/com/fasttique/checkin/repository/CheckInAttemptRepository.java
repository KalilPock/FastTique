package br.com.fasttique.checkin.repository;

import br.com.fasttique.checkin.domain.CheckInAttempt;
import br.com.fasttique.checkin.domain.CheckInResult;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CheckInAttemptRepository extends JpaRepository<CheckInAttempt, Long> {

    boolean existsByDeviceIdAndClientEventId(String deviceId, UUID clientEventId);

    List<CheckInAttempt> findByEventIdOrderByReceivedAtDesc(UUID eventId);

    List<CheckInAttempt> findByEventIdAndResultInOrderByReceivedAtDesc(UUID eventId, List<CheckInResult> results);
}
