package com.eventsphere.show.repository;

import com.eventsphere.event.entity.Event;
import com.eventsphere.show.entity.Show;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ShowRepository extends JpaRepository<Show, Long> {

    interface EventNextShowProjection {
        Long getEventId();

        Instant getNextShowAt();
    }

    interface EventCityProjection {
        Long getEventId();

        String getCity();
    }

    @Query("SELECT s.venue.venueId FROM Show s WHERE s.showId = :showId")
    Optional<Long> findVenueIdByShowId(@Param("showId") Long showId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Show s WHERE s.showId = :showId")
    Optional<Show> findByIdWithLock(@Param("showId") Long showId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Show s WHERE s.event.eventId = :eventId ORDER BY s.showId ASC")
    List<Show> findByEventIdOrderByShowIdAscWithLock(@Param("eventId") Long eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Show s WHERE s.venue.venueId = :venueId " +
            "AND s.status <> :excludedShowStatus " +
            "AND EXISTS (SELECT 1 FROM Event e WHERE e = s.event AND e.status <> :excludedEventStatus) " +
            "ORDER BY s.showId ASC")
    List<Show> findRelevantShowsByVenueIdOrderByShowIdAscWithLock(@Param("venueId") Long venueId,
                                                                   @Param("excludedShowStatus") Show.ShowStatus excludedShowStatus,
                                                                   @Param("excludedEventStatus") Event.EventStatus excludedEventStatus);

    @EntityGraph(attributePaths = {"event", "event.organizer", "venue"})
    Optional<Show> findWithDetailsByShowId(Long showId);

    List<Show> findByEvent_EventId(Long eventId);

    @EntityGraph(attributePaths = {"event", "venue"})
    List<Show> findByEvent_EventIdOrderByStartsAtAscShowIdAsc(Long eventId);

    List<Show> findByVenue_VenueId(Long venueId);

    List<Show> findByEvent_EventIdAndStatus(Long eventId, Show.ShowStatus status);

    @EntityGraph(attributePaths = {"event", "venue"})
    List<Show> findByEvent_EventIdAndStatusOrderByStartsAtAscShowIdAsc(Long eventId, Show.ShowStatus status);

    long countByEvent_EventIdAndStatus(Long eventId, Show.ShowStatus status);

    @Query("SELECT s.event.eventId AS eventId, MIN(s.startsAt) AS nextShowAt " +
            "FROM Show s " +
            "WHERE s.event.eventId IN :eventIds " +
            "AND s.status = :status " +
            "AND s.startsAt > :now " +
            "GROUP BY s.event.eventId")
    List<EventNextShowProjection> findNextShowAtByEventIds(@Param("eventIds") Collection<Long> eventIds,
                                                           @Param("status") Show.ShowStatus status,
                                                           @Param("now") Instant now);

    @Query("SELECT DISTINCT s.event.eventId AS eventId, s.venue.city AS city " +
            "FROM Show s " +
            "WHERE s.event.eventId IN :eventIds " +
            "AND s.status = :status " +
            "ORDER BY s.venue.city ASC")
    List<EventCityProjection> findDistinctCitiesByEventIds(@Param("eventIds") Collection<Long> eventIds,
                                                           @Param("status") Show.ShowStatus status);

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
