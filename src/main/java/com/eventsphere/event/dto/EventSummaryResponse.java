package com.eventsphere.event.dto;

import com.eventsphere.event.entity.Event;

import java.time.Instant;
import java.util.List;

public record EventSummaryResponse(
        Long eventId,
        String title,
        String slug,
        String bannerImageUrl,
        Long categoryId,
        String categoryName,
        String organizerName,
        Instant publishedAt,
        Instant nextShowAt,
        List<String> cities
) {
    public static EventSummaryResponse fromEntity(Event event, Instant nextShowAt, List<String> cities) {
        return new EventSummaryResponse(
                event.getEventId(),
                event.getTitle(),
                event.getSlug(),
                event.getBannerImageUrl(),
                event.getCategory() != null ? event.getCategory().getCategoryId() : null,
                event.getCategory() != null ? event.getCategory().getCategoryName() : null,
                event.getOrganizer() != null ? event.getOrganizer().getFullName() : null,
                event.getPublishedAt(),
                nextShowAt,
                cities != null ? List.copyOf(cities) : List.of()
        );
    }
}
