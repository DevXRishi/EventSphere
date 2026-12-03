package com.eventsphere.show.controller;

import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.show.dto.CreateShowRequest;
import com.eventsphere.show.dto.ShowResponse;
import com.eventsphere.show.service.ShowService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class ShowController {

    private final ShowService showService;

    public ShowController(ShowService showService) {
        this.showService = showService;
    }

    @PostMapping("/events/{eventId}/shows")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<ShowResponse> createShow(
            @PathVariable Long eventId,
            @Valid @RequestBody CreateShowRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        ShowResponse response = showService.createShow(eventId, request, userDetails.getUserId(), userDetails.isAdmin());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/events/{eventId}/shows")
    public ResponseEntity<List<ShowResponse>> getShowsForEvent(
            @PathVariable Long eventId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        Long currentUserId = userDetails != null ? userDetails.getUserId() : null;
        boolean isAdmin = userDetails != null && userDetails.isAdmin();
        return ResponseEntity.ok(showService.getShowsForEvent(eventId, currentUserId, isAdmin));
    }

    @PostMapping("/shows/{showId}/cancel")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<ShowResponse> cancelShow(
            @PathVariable Long showId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(showService.cancelShow(showId, userDetails.getUserId(), userDetails.isAdmin()));
    }
}
