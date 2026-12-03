package com.eventsphere.event.repository;

import com.eventsphere.event.entity.Event;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<Event, Long> {

    Optional<Event> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsBySlugAndEventIdNot(String slug, Long eventId);

    List<Event> findByOrganizer_UserId(Long organizerId);

    List<Event> findByStatus(Event.EventStatus status);

    List<Event> findByCategory_CategoryIdAndStatus(Long categoryId, Event.EventStatus status);
}
