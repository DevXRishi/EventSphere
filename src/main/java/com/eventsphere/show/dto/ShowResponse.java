package com.eventsphere.show.dto;

import com.eventsphere.show.entity.Show;

import java.time.Instant;

public record ShowResponse(
        Long showId,
        Long eventId,
        String eventTitle,
        Long venueId,
        String venueName,
        String venueCity,
        Instant startsAt,
        Instant endsAt,
        String status,
        Instant createdAt,
        Instant updatedAt
) {
    public static ShowResponse fromEntity(Show show) {
        return new ShowResponse(
                show.getShowId(),
                show.getEvent() != null ? show.getEvent().getEventId() : null,
                show.getEvent() != null ? show.getEvent().getTitle() : null,
                show.getVenue() != null ? show.getVenue().getVenueId() : null,
                show.getVenue() != null ? show.getVenue().getVenueName() : null,
                show.getVenue() != null ? show.getVenue().getCity() : null,
                show.getStartsAt(),
                show.getEndsAt(),
                show.getStatus() != null ? show.getStatus().name() : null,
                show.getCreatedAt(),
                show.getUpdatedAt()
        );
    }
}
