package com.eventsphere.booking.repository;

import com.eventsphere.booking.entity.Booking;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.bookingId = :bookingId")
    Optional<Booking> findByIdWithLock(@Param("bookingId") Long bookingId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.show.showId IN :showIds AND b.status IN :statuses ORDER BY b.bookingId ASC")
    List<Booking> findActiveByShowIdsOrderByBookingIdAscWithLock(@Param("showIds") Collection<Long> showIds,
                                                                 @Param("statuses") Collection<Booking.BookingStatus> statuses);

    @EntityGraph(attributePaths = {"customer", "show", "show.event", "show.venue"})
    Optional<Booking> findWithDetailsByBookingId(Long bookingId);

    @EntityGraph(attributePaths = {"customer", "show", "show.event", "show.venue"})
    Optional<Booking> findWithDetailsByBookingReference(String bookingReference);

    @EntityGraph(attributePaths = {"show", "show.event", "show.venue"})
    Page<Booking> findByCustomer_UserId(Long customerId, Pageable pageable);

    @EntityGraph(attributePaths = {"show", "show.event", "show.venue"})
    Page<Booking> findByCustomer_UserIdAndStatus(Long customerId, Booking.BookingStatus status, Pageable pageable);

    @Query("SELECT b.bookingId FROM Booking b WHERE b.status = :status AND b.expiresAt <= :cutoff ORDER BY b.expiresAt ASC, b.bookingId ASC")
    List<Long> findExpiredBookingIds(@Param("status") Booking.BookingStatus status,
                                     @Param("cutoff") Instant cutoff,
                                     Pageable pageable);

    Optional<Booking> findByBookingReference(String bookingReference);

    List<Booking> findByCustomer_UserId(Long customerId);

    List<Booking> findByCustomer_UserIdAndStatus(Long customerId, Booking.BookingStatus status);

    List<Booking> findByShow_ShowId(Long showId);

    List<Booking> findByStatusAndExpiresAtBefore(Booking.BookingStatus status, Instant dateTime);
}
