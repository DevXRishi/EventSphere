package com.eventsphere.booking.dto;

import com.eventsphere.booking.entity.Booking;
import com.eventsphere.show.entity.Show;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record BookingResponse(
        Long bookingId,
        String bookingReference,
        Long customerId,
        Long showId,
        Long eventId,
        String eventTitle,
        Long venueId,
        String venueName,
        String venueCity,
        Instant showStartsAt,
        Instant showEndsAt,
        String status,
        BigDecimal subtotal,
        BigDecimal totalAmount,
        String currency,
        Instant expiresAt,
        Instant confirmedAt,
        Instant createdAt,
        Instant updatedAt,
        List<BookingItemResponse> items
) {
    public static BookingResponse fromEntity(Booking booking, List<BookingItemResponse> items) {
        Show show = booking.getShow();
        return new BookingResponse(
                booking.getBookingId(),
                booking.getBookingReference(),
                booking.getCustomer() != null ? booking.getCustomer().getUserId() : null,
                show != null ? show.getShowId() : null,
                show != null && show.getEvent() != null ? show.getEvent().getEventId() : null,
                show != null && show.getEvent() != null ? show.getEvent().getTitle() : null,
                show != null && show.getVenue() != null ? show.getVenue().getVenueId() : null,
                show != null && show.getVenue() != null ? show.getVenue().getVenueName() : null,
                show != null && show.getVenue() != null ? show.getVenue().getCity() : null,
                show != null ? show.getStartsAt() : null,
                show != null ? show.getEndsAt() : null,
                booking.getStatus() != null ? booking.getStatus().name() : null,
                booking.getSubtotal(),
                booking.getTotalAmount(),
                booking.getCurrency(),
                booking.getExpiresAt(),
                booking.getConfirmedAt(),
                booking.getCreatedAt(),
                booking.getUpdatedAt(),
                items != null ? List.copyOf(items) : List.of()
        );
    }
}
