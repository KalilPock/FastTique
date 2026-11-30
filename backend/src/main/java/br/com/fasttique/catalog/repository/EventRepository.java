package br.com.fasttique.catalog.repository;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.domain.EventStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EventRepository extends JpaRepository<Event, UUID> {

    Optional<Event> findBySlug(String slug);

    Optional<Event> findBySlugAndStatus(String slug, EventStatus status);

    List<Event> findByOrganizationIdOrderByStartsAtAsc(UUID organizationId);

    List<Event> findByStatusOrderByStartsAtAsc(EventStatus status);

    boolean existsBySlug(String slug);
}
