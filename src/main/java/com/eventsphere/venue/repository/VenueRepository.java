package com.eventsphere.venue.repository;

import com.eventsphere.venue.entity.Venue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VenueRepository extends JpaRepository<Venue, Long> {

    List<Venue> findByCityIgnoreCase(String city);

    List<Venue> findByCreatedBy_UserId(Long userId);
}
