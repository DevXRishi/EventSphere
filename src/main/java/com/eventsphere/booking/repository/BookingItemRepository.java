package com.eventsphere.booking.repository;

import com.eventsphere.booking.entity.BookingItem;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface BookingItemRepository extends JpaRepository<BookingItem, Long> {

    interface BookingItemQuantityProjection {
        Long getBookingId();

        int getTotalQuantity();
    }

    @EntityGraph(attributePaths = {"ticketType"})
    List<BookingItem> findByBooking_BookingIdOrderByBookingItemIdAsc(Long bookingId);

    @EntityGraph(attributePaths = {"ticketType"})
    List<BookingItem> findByBooking_BookingIdInOrderByBooking_BookingIdAscBookingItemIdAsc(Collection<Long> bookingIds);

    @Query("SELECT bi.booking.bookingId AS bookingId, COALESCE(SUM(bi.quantity), 0) AS totalQuantity " +
            "FROM BookingItem bi WHERE bi.booking.bookingId IN :bookingIds GROUP BY bi.booking.bookingId")
    List<BookingItemQuantityProjection> sumQuantityByBookingIds(@Param("bookingIds") Collection<Long> bookingIds);

    List<BookingItem> findByBooking_BookingId(Long bookingId);
}
