package com.eventsphere.inventory.controller;

import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.inventory.dto.CreateTicketTypeRequest;
import com.eventsphere.inventory.dto.TicketTypeResponse;
import com.eventsphere.inventory.dto.UpdateTicketTypeRequest;
import com.eventsphere.inventory.dto.UpdateTicketTypeStatusRequest;
import com.eventsphere.inventory.service.TicketTypeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/shows/{showId}/ticket-types")
public class TicketTypeController {

    private final TicketTypeService ticketTypeService;

    public TicketTypeController(TicketTypeService ticketTypeService) {
        this.ticketTypeService = ticketTypeService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<TicketTypeResponse> createTicketType(
            @PathVariable Long showId,
            @Valid @RequestBody CreateTicketTypeRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        TicketTypeResponse response = ticketTypeService.createTicketType(
                showId, request, userDetails.getUserId(), userDetails.isAdmin());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<TicketTypeResponse>> getTicketTypes(
            @PathVariable Long showId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        Long currentUserId = userDetails != null ? userDetails.getUserId() : null;
        boolean isAdmin = userDetails != null && userDetails.isAdmin();
        return ResponseEntity.ok(ticketTypeService.getTicketTypesForShow(showId, currentUserId, isAdmin));
    }

    @GetMapping("/{ticketTypeId}")
    public ResponseEntity<TicketTypeResponse> getTicketTypeById(
            @PathVariable Long showId,
            @PathVariable Long ticketTypeId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        Long currentUserId = userDetails != null ? userDetails.getUserId() : null;
        boolean isAdmin = userDetails != null && userDetails.isAdmin();
        return ResponseEntity.ok(ticketTypeService.getTicketTypeById(showId, ticketTypeId, currentUserId, isAdmin));
    }

    @PutMapping("/{ticketTypeId}")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<TicketTypeResponse> updateTicketType(
            @PathVariable Long showId,
            @PathVariable Long ticketTypeId,
            @Valid @RequestBody UpdateTicketTypeRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(ticketTypeService.updateTicketType(
                showId, ticketTypeId, request, userDetails.getUserId(), userDetails.isAdmin()));
    }

    @PatchMapping("/{ticketTypeId}/status")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public ResponseEntity<TicketTypeResponse> updateTicketTypeStatus(
            @PathVariable Long showId,
            @PathVariable Long ticketTypeId,
            @Valid @RequestBody UpdateTicketTypeStatusRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(ticketTypeService.updateTicketTypeStatus(
                showId, ticketTypeId, request, userDetails.getUserId(), userDetails.isAdmin()));
    }
}
