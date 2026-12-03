package com.eventsphere.show.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record CreateShowRequest(
        @NotNull(message = "Venue ID is required")
        Long venueId,

        @NotNull(message = "Start time is required")
        Instant startsAt,

        @NotNull(message = "End time is required")
        Instant endsAt
) {
}
