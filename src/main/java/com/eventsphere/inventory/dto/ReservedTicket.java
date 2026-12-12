package com.eventsphere.inventory.dto;

import java.math.BigDecimal;

public record ReservedTicket(
        Long ticketTypeId,
        String ticketName,
        BigDecimal unitPrice,
        int reservedQuantity,
        BigDecimal lineTotal
) {
}
