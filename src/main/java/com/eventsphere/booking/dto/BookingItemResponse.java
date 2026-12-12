package com.eventsphere.booking.dto;

import com.eventsphere.booking.entity.BookingItem;

import java.math.BigDecimal;

public record BookingItemResponse(
        Long bookingItemId,
        Long ticketTypeId,
        String ticketName,
        Integer quantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
) {
    public static BookingItemResponse fromEntity(BookingItem item) {
        return new BookingItemResponse(
                item.getBookingItemId(),
                item.getTicketType() != null ? item.getTicketType().getTicketTypeId() : null,
                item.getTicketType() != null ? item.getTicketType().getTicketName() : null,
                item.getQuantity(),
                item.getUnitPrice(),
                item.getLineTotal()
        );
    }
}
