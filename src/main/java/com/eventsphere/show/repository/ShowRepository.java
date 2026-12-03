package com.eventsphere.show.repository;

import com.eventsphere.event.entity.Event;
import com.eventsphere.show.entity.Show;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface ShowRepository extends JpaRepository<Show, Long> {

    List<Show> findByEvent_EventId(Long eventId);

    List<Show> findByVenue_VenueId(Long venueId);

    List<Show> findByEvent_EventIdAndStatus(Long eventId, Show.ShowStatus status);

    long countByEvent_EventIdAndStatus(Long eventId, Show.ShowStatus status);

    @Query("SELECT COUNT(s) > 0 FROM Show s WHERE s.venue.venueId = :venueId " +
            "AND s.status != :excludedShowStatus " +
            "AND s.event.status != :excludedEventStatus " +
            "AND s.startsAt < :endsAt AND s.endsAt > :startsAt")
    boolean existsOverlappingShow(@Param("venueId") Long venueId,
                                  @Param("startsAt") Instant startsAt,
                                  @Param("endsAt") Instant endsAt,
                                  @Param("excludedShowStatus") Show.ShowStatus excludedShowStatus,
                                  @Param("excludedEventStatus") Event.EventStatus excludedEventStatus);
}
