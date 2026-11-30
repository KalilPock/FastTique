package br.com.fasttique.checkin.repository;

import br.com.fasttique.checkin.domain.DoorSaleEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DoorSaleEntryRepository extends JpaRepository<DoorSaleEntry, Long> {

    boolean existsByDeviceIdAndClientEventId(String deviceId, UUID clientEventId);

    Optional<DoorSaleEntry> findByDeviceIdAndClientEventId(String deviceId, UUID clientEventId);

    List<DoorSaleEntry> findByEventIdOrderByCreatedAtAsc(UUID eventId);
}
