package com.eventsphere.event.controller;

import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.common.response.PagedResponse;
import com.eventsphere.event.dto.CreateEventRequest;
import com.eventsphere.event.dto.EventResponse;
import com.eventsphere.event.dto.EventSummaryResponse;
import com.eventsphere.event.dto.UpdateEventRequest;
import com.eventsphere.event.service.EventDiscoveryService;
import com.eventsphere.event.service.EventService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/events")
public class EventController {

    private final EventService eventService;
    private final EventDiscoveryService eventDiscoveryService;

    public EventController(EventService eventService, EventDiscoveryService eventDiscoveryService) {
        this.eventService = eventService;
        this.eventDiscoveryService = eventDiscoveryService;
    }

    @GetMapping
    public ResponseEntity<PagedResponse<EventSummaryResponse>> discoverEvents(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Boolean upcomingOnly,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        return ResponseEntity.ok(eventDiscoveryService.discoverEvents(
                q, categoryId, city, from, to, upcomingOnly, page, size, sortBy, sortDir));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<EventResponse> createEvent(
            @Valid @RequestBody CreateEventRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        EventResponse response = eventService.createEvent(request, userDetails.getUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/my-events")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<List<EventResponse>> getMyEvents(@AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(eventService.getMyEvents(userDetails.getUserId()));
    }

    @GetMapping("/slug/{slug}")
    public ResponseEntity<EventResponse> getEventBySlug(
            @PathVariable String slug,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        Long currentUserId = userDetails != null ? userDetails.getUserId() : null;
        boolean isAdmin = userDetails != null && userDetails.isAdmin();
        return ResponseEntity.ok(eventService.getEventBySlug(slug, currentUserId, isAdmin));
    }

    @GetMapping("/{eventId}")
    public ResponseEntity<EventResponse> getEventById(
            @PathVariable Long eventId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        Long currentUserId = userDetails != null ? userDetails.getUserId() : null;
        boolean isAdmin = userDetails != null && userDetails.isAdmin();
        return ResponseEntity.ok(eventService.getEventById(eventId, currentUserId, isAdmin));
    }

    @PutMapping("/{eventId}")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<EventResponse> updateEvent(
            @PathVariable Long eventId,
            @Valid @RequestBody UpdateEventRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(eventService.updateEvent(eventId, request, userDetails.getUserId(), userDetails.isAdmin()));
    }

    @PostMapping("/{eventId}/publish")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<EventResponse> publishEvent(
            @PathVariable Long eventId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(eventService.publishEvent(eventId, userDetails.getUserId(), userDetails.isAdmin()));
    }

    @PostMapping("/{eventId}/cancel")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<EventResponse> cancelEvent(
            @PathVariable Long eventId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(eventService.cancelEvent(eventId, userDetails.getUserId(), userDetails.isAdmin()));
    }
}
