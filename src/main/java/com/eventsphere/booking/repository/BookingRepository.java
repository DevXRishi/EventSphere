package com.eventsphere.booking.repository;

import com.eventsphere.booking.entity.Booking;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Optional<Booking> findByBookingReference(String bookingReference);

    List<Booking> findByCustomer_UserId(Long customerId);

    List<Booking> findByCustomer_UserIdAndStatus(Long customerId, Booking.BookingStatus status);

    List<Booking> findByShow_ShowId(Long showId);

    List<Booking> findByStatusAndExpiresAtBefore(Booking.BookingStatus status, Instant dateTime);
}
