package com.eventsphere.venue.controller;

import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.venue.dto.CreateVenueRequest;
import com.eventsphere.venue.dto.UpdateVenueRequest;
import com.eventsphere.venue.dto.VenueResponse;
import com.eventsphere.venue.service.VenueService;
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

import java.util.List;

@RestController
@RequestMapping("/api/v1/venues")
public class VenueController {

    private final VenueService venueService;

    public VenueController(VenueService venueService) {
        this.venueService = venueService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<VenueResponse> createVenue(
            @Valid @RequestBody CreateVenueRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        VenueResponse response = venueService.createVenue(request, userDetails.getUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<VenueResponse>> getVenues(@RequestParam(required = false) String city) {
        return ResponseEntity.ok(venueService.getVenues(city));
    }

    @GetMapping("/{venueId}")
    public ResponseEntity<VenueResponse> getVenueById(@PathVariable Long venueId) {
        return ResponseEntity.ok(venueService.getVenueById(venueId));
    }

    @PutMapping("/{venueId}")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<VenueResponse> updateVenue(
            @PathVariable Long venueId,
            @Valid @RequestBody UpdateVenueRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        VenueResponse response = venueService.updateVenue(venueId, request, userDetails.getUserId(), userDetails.isAdmin());
        return ResponseEntity.ok(response);
    }
}
