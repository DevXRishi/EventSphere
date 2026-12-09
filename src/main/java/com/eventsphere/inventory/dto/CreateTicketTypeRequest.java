package com.eventsphere.inventory.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public record CreateTicketTypeRequest(
        @NotBlank(message = "Ticket name is required")
        @Size(max = 100, message = "Ticket name must not exceed 100 characters")
        String ticketName,

        String description,

        @NotNull(message = "Price is required")
        @DecimalMin(value = "0.00", inclusive = true, message = "Price cannot be negative")
        @Digits(integer = 10, fraction = 2, message = "Price must have at most 10 integer digits and 2 fractional digits")
        BigDecimal price,

        @NotNull(message = "Total quantity is required")
        @Min(value = 0, message = "Total quantity cannot be negative")
        Integer totalQuantity,

        Instant salesStartAt,

        Instant salesEndAt
) {
}
