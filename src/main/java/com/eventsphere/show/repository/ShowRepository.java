package com.eventsphere.show.repository;

import com.eventsphere.show.entity.Show;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ShowRepository extends JpaRepository<Show, Long> {

    List<Show> findByEvent_EventId(Long eventId);

    List<Show> findByVenue_VenueId(Long venueId);

    List<Show> findByEvent_EventIdAndStatus(Long eventId, Show.ShowStatus status);
}
