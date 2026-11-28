package com.eventsphere.booking.repository;

import com.eventsphere.booking.entity.BookingItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BookingItemRepository extends JpaRepository<BookingItem, Long> {

    List<BookingItem> findByBooking_BookingId(Long bookingId);
}
