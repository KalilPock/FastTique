package br.com.fasttique.checkin.repository;

import br.com.fasttique.checkin.domain.DoorSaleEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DoorSaleEntryRepository extends JpaRepository<DoorSaleEntry, Long> {

    boolean existsByDeviceIdAndClientEventId(String deviceId, UUID clientEventId);

    Optional<DoorSaleEntry> findByDeviceIdAndClientEventId(String deviceId, UUID clientEventId);

    List<DoorSaleEntry> findByEventIdOrderByCreatedAtAsc(UUID eventId);

    @Query("select coalesce(sum(d.delta), 0) from DoorSaleEntry d where d.eventId = :eventId")
    long sumDeltaByEventId(@Param("eventId") UUID eventId);
}
