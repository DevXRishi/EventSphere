package com.eventsphere.booking.dto;

import com.eventsphere.booking.entity.Booking;
import com.eventsphere.show.entity.Show;

import java.math.BigDecimal;
import java.time.Instant;

public record BookingSummaryResponse(
        Long bookingId,
        String bookingReference,
        Long showId,
        Long eventId,
        String eventTitle,
        String venueName,
        String venueCity,
        Instant showStartsAt,
        String status,
        Integer totalTickets,
        BigDecimal totalAmount,
        String currency,
        Instant expiresAt,
        Instant confirmedAt,
        Instant createdAt
) {
    public static BookingSummaryResponse fromEntity(Booking booking, int totalTickets) {
        Show show = booking.getShow();
        return new BookingSummaryResponse(
                booking.getBookingId(),
                booking.getBookingReference(),
                show != null ? show.getShowId() : null,
                show != null && show.getEvent() != null ? show.getEvent().getEventId() : null,
                show != null && show.getEvent() != null ? show.getEvent().getTitle() : null,
                show != null && show.getVenue() != null ? show.getVenue().getVenueName() : null,
                show != null && show.getVenue() != null ? show.getVenue().getCity() : null,
                show != null ? show.getStartsAt() : null,
                booking.getStatus() != null ? booking.getStatus().name() : null,
                totalTickets,
                booking.getTotalAmount(),
                booking.getCurrency(),
                booking.getExpiresAt(),
                booking.getConfirmedAt(),
                booking.getCreatedAt()
        );
    }
}
