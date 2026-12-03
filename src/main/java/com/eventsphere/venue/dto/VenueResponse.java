package com.eventsphere.venue.dto;

import com.eventsphere.venue.entity.Venue;

import java.time.Instant;

public record VenueResponse(
        Long venueId,
        String venueName,
        String addressLine,
        String city,
        String state,
        String country,
        String postalCode,
        Integer capacity,
        Long createdByUserId,
        Instant createdAt
) {
    public static VenueResponse fromEntity(Venue venue) {
        return new VenueResponse(
                venue.getVenueId(),
                venue.getVenueName(),
                venue.getAddressLine(),
                venue.getCity(),
                venue.getState(),
                venue.getCountry(),
                venue.getPostalCode(),
                venue.getCapacity(),
                venue.getCreatedBy() != null ? venue.getCreatedBy().getUserId() : null,
                venue.getCreatedAt()
        );
    }
}
