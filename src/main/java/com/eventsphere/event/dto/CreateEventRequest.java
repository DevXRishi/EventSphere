package com.eventsphere.event.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateEventRequest(
        @NotNull(message = "Category ID is required")
        Long categoryId,

        @NotBlank(message = "Event title is required")
        @Size(max = 200, message = "Event title must not exceed 200 characters")
        String title,

        String description,

        String bannerImageUrl
) {
}
