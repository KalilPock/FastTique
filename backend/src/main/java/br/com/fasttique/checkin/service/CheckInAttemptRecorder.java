package br.com.fasttique.checkin.service;

import br.com.fasttique.checkin.domain.CheckInAttempt;
import br.com.fasttique.checkin.domain.CheckInResult;
import br.com.fasttique.checkin.domain.CheckInSource;
import br.com.fasttique.checkin.repository.CheckInAttemptRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persists check-in audit attempts idempotently. The insert uses
 * {@code ON CONFLICT (device_id, client_event_id) DO NOTHING} so a concurrent
 * delivery of the same client event (P1.12) replays the stored result instead of
 * surfacing a {@link DataIntegrityViolationException} as HTTP 500.
 */
@Service
public class CheckInAttemptRecorder {

    private final CheckInAttemptRepository repository;

    public CheckInAttemptRecorder(CheckInAttemptRepository repository) {
        this.repository = repository;
    }

    public RecordedAttempt record(UUID organizationId, UUID eventId, UUID ticketId,
                                  String qrTokenPresented, UUID operatorUserId, String deviceId,
                                  UUID clientEventId, CheckInSource source, CheckInResult result,
                                  boolean locallyValidated, Instant scannedAt) {
        int inserted = repository.insertIfAbsent(organizationId, eventId, ticketId, qrTokenPresented,
                operatorUserId, deviceId, clientEventId, source.name(), result.name(),
                locallyValidated, scannedAt);
        Optional<CheckInAttempt> stored = repository.findByDeviceIdAndClientEventId(deviceId, clientEventId);
        if (stored.isPresent()) {
            return new RecordedAttempt(stored.get(), inserted == 1);
        }
        throw new IllegalStateException("Check-in attempt não persistido para " + clientEventId);
    }

    public record RecordedAttempt(CheckInAttempt attempt, boolean inserted) {
    }
}
