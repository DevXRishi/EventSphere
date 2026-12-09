package com.eventsphere.inventory.dto;

import com.eventsphere.show.entity.ShowTicketType;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

public record TicketTypeResponse(
        Long ticketTypeId,
        Long showId,
        String ticketName,
        String description,
        BigDecimal price,
        Integer totalQuantity,
        Integer heldQuantity,
        Integer soldQuantity,
        Integer availableQuantity,
        Instant salesStartAt,
        Instant salesEndAt,
        @JsonProperty("isActive")
        boolean isActive,
        Instant createdAt,
        Instant updatedAt
) {
    public static TicketTypeResponse fromEntity(ShowTicketType ticketType) {
        return new TicketTypeResponse(
                ticketType.getTicketTypeId(),
                ticketType.getShow() != null ? ticketType.getShow().getShowId() : null,
                ticketType.getTicketName(),
                ticketType.getDescription(),
                ticketType.getPrice(),
                ticketType.getTotalQuantity(),
                ticketType.getHeldQuantity(),
                ticketType.getSoldQuantity(),
                ticketType.getAvailableQuantity(),
                ticketType.getSalesStartAt(),
                ticketType.getSalesEndAt(),
                ticketType.isActive(),
                ticketType.getCreatedAt(),
                ticketType.getUpdatedAt()
        );
    }
}
