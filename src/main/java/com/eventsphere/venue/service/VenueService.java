package com.eventsphere.venue.service;

import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.entity.Event;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.venue.dto.CreateVenueRequest;
import com.eventsphere.venue.dto.UpdateVenueRequest;
import com.eventsphere.venue.dto.VenueResponse;
import com.eventsphere.venue.entity.Venue;
import com.eventsphere.venue.repository.VenueRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class VenueService {

    private final VenueRepository venueRepository;
    private final UserRepository userRepository;
    private final ShowRepository showRepository;
    private final TicketTypeRepository ticketTypeRepository;

    public VenueService(VenueRepository venueRepository,
                        UserRepository userRepository,
                        ShowRepository showRepository,
                        TicketTypeRepository ticketTypeRepository) {
        this.venueRepository = venueRepository;
        this.userRepository = userRepository;
        this.showRepository = showRepository;
        this.ticketTypeRepository = ticketTypeRepository;
    }

    @Transactional
    public VenueResponse createVenue(CreateVenueRequest request, Long currentUserId) {
        User creator = userRepository.findById(currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + currentUserId));

        Venue venue = new Venue(
                request.venueName().trim(),
                request.addressLine().trim(),
                request.city().trim(),
                request.state() != null ? request.state().trim() : null,
                request.country().trim(),
                request.postalCode().trim(),
                request.capacity(),
                creator
        );

        Venue saved = venueRepository.save(venue);
        return VenueResponse.fromEntity(saved);
    }

    public List<VenueResponse> getVenues(String city) {
        List<Venue> venues;
        if (city != null && !city.isBlank()) {
            venues = venueRepository.findByCityIgnoreCase(city.trim());
        } else {
            venues = venueRepository.findAll();
        }
        return venues.stream().map(VenueResponse::fromEntity).toList();
    }

    public VenueResponse getVenueById(Long venueId) {
        Venue venue = getVenueEntity(venueId);
        return VenueResponse.fromEntity(venue);
    }

    public Venue getVenueEntity(Long venueId) {
        return venueRepository.findById(venueId)
                .orElseThrow(() -> new ResourceNotFoundException("Venue not found with id: " + venueId));
    }

    @Transactional
    public VenueResponse updateVenue(Long venueId, UpdateVenueRequest request, Long currentUserId, boolean isAdmin) {
        // Lock Venue (Level 1) before any Show locks (Level 2) to stay strictly deadlock-free
        // with TicketTypeService capacity allocations, which also lock Venue -> Show.
        Venue venue = venueRepository.findByIdWithLock(venueId)
                .orElseThrow(() -> new ResourceNotFoundException("Venue not found with id: " + venueId));

        if (venue.getCreatedBy() != null) {
            if (!venue.getCreatedBy().getUserId().equals(currentUserId) && !isAdmin) {
                throw new AccessDeniedException("You do not have permission to update this venue");
            }
        } else {
            if (!isAdmin) {
                throw new AccessDeniedException("Only administrators can update system-managed venues");
            }
        }

        if (request.capacity() < venue.getCapacity()) {
            validateCapacityReductionAgainstShows(venueId, request.capacity());
        }

        venue.setVenueName(request.venueName().trim());
        venue.setAddressLine(request.addressLine().trim());
        venue.setCity(request.city().trim());
        venue.setState(request.state() != null ? request.state().trim() : null);
        venue.setCountry(request.country().trim());
        venue.setPostalCode(request.postalCode().trim());
        venue.setCapacity(request.capacity());

        Venue updated = venueRepository.saveAndFlush(venue);
        return VenueResponse.fromEntity(updated);
    }

    private void validateCapacityReductionAgainstShows(Long venueId, int newCapacity) {
        List<Show> relevantShows = showRepository.findRelevantShowsByVenueIdOrderByShowIdAscWithLock(
                venueId,
                Show.ShowStatus.CANCELLED,
                Event.EventStatus.CANCELLED
        );
        if (relevantShows.isEmpty()) {
            return;
        }

        List<Long> showIds = relevantShows.stream()
                .map(Show::getShowId)
                .toList();

        List<TicketTypeRepository.ShowAllocatedQuantityProjection> allocations =
                ticketTypeRepository.sumTotalQuantityByShowIds(showIds);

        for (TicketTypeRepository.ShowAllocatedQuantityProjection allocation : allocations) {
            if (allocation.getTotalAllocated() > newCapacity) {
                throw new InvalidStateTransitionException(
                        "Cannot reduce venue capacity to " + newCapacity
                                + " because show " + allocation.getShowId()
                                + " already has " + allocation.getTotalAllocated() + " allocated tickets");
            }
        }
    }
}
