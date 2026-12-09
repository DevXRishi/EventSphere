package com.eventsphere.venue.repository;

import com.eventsphere.venue.entity.Venue;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VenueRepository extends JpaRepository<Venue, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Venue v WHERE v.venueId = :venueId")
    Optional<Venue> findByIdWithLock(@Param("venueId") Long venueId);

    List<Venue> findByCityIgnoreCase(String city);

    List<Venue> findByCreatedBy_UserId(Long userId);
}
