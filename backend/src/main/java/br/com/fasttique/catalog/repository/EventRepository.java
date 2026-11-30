package br.com.fasttique.catalog.repository;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.EventStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EventRepository extends JpaRepository<Event, UUID> {

    Optional<Event> findBySlug(String slug);

    Optional<Event> findBySlugAndStatus(String slug, EventStatus status);

    List<Event> findByOrganizationIdOrderByStartsAtAsc(UUID organizationId);

    List<Event> findByStatusOrderByStartsAtAsc(EventStatus status);

    boolean existsBySlug(String slug);

    /**
     * Locks the event row before accepting a door counter decrement so the
     * consolidated total can never go below zero (data-model §3.9).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Event e where e.id = :id")
    Optional<Event> lockById(@Param("id") UUID id);
}
