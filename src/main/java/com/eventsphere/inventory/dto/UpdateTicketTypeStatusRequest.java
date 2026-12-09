package com.eventsphere.inventory.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotNull;

public record UpdateTicketTypeStatusRequest(
        @JsonAlias("isActive")
        @NotNull(message = "Active status is required")
        Boolean active
) {
}
