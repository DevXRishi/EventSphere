package com.eventsphere.event.repository;

import com.eventsphere.event.entity.Event;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<Event, Long>, JpaSpecificationExecutor<Event> {

    @Override
    @EntityGraph(attributePaths = {"category", "organizer"})
    Page<Event> findAll(Specification<Event> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"category", "organizer"})
    Optional<Event> findWithDetailsByEventId(Long eventId);

    @EntityGraph(attributePaths = {"category", "organizer"})
    Optional<Event> findWithDetailsBySlug(String slug);

    Optional<Event> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsBySlugAndEventIdNot(String slug, Long eventId);

    List<Event> findByOrganizer_UserId(Long organizerId);

    List<Event> findByStatus(Event.EventStatus status);

    List<Event> findByCategory_CategoryIdAndStatus(Long categoryId, Event.EventStatus status);
}
