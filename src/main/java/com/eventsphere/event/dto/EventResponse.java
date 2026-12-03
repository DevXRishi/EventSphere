package com.eventsphere.event.dto;

import com.eventsphere.event.entity.Event;

import java.time.Instant;

public record EventResponse(
        Long eventId,
        Long organizerId,
        String organizerName,
        Long categoryId,
        String categoryName,
        String title,
        String slug,
        String description,
        String bannerImageUrl,
        String status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static EventResponse fromEntity(Event event) {
        return new EventResponse(
                event.getEventId(),
                event.getOrganizer() != null ? event.getOrganizer().getUserId() : null,
                event.getOrganizer() != null ? event.getOrganizer().getFullName() : null,
                event.getCategory() != null ? event.getCategory().getCategoryId() : null,
                event.getCategory() != null ? event.getCategory().getCategoryName() : null,
                event.getTitle(),
                event.getSlug(),
                event.getDescription(),
                event.getBannerImageUrl(),
                event.getStatus() != null ? event.getStatus().name() : null,
                event.getPublishedAt(),
                event.getCreatedAt(),
                event.getUpdatedAt()
        );
    }
}
