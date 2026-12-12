package com.eventsphere.booking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record CreateBookingRequest(
        @NotNull(message = "Show ID is required")
        Long showId,

        @NotEmpty(message = "At least one ticket item is required")
        @Valid
        List<BookingItemRequest> items
) {
}
