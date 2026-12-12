package com.eventsphere.show.service;

import com.eventsphere.booking.service.BookingExpirationService;
import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.show.dto.CreateShowRequest;
import com.eventsphere.show.dto.ShowResponse;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.venue.entity.Venue;
import com.eventsphere.venue.repository.VenueRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class ShowService {

    private final ShowRepository showRepository;
    private final EventRepository eventRepository;
    private final VenueRepository venueRepository;
    private final BookingExpirationService bookingExpirationService;

    public ShowService(ShowRepository showRepository,
                       EventRepository eventRepository,
                       VenueRepository venueRepository,
                       BookingExpirationService bookingExpirationService) {
        this.showRepository = showRepository;
        this.eventRepository = eventRepository;
        this.venueRepository = venueRepository;
        this.bookingExpirationService = bookingExpirationService;
    }

    @Transactional
    public ShowResponse createShow(Long eventId, CreateShowRequest request, Long currentUserId, boolean isAdmin) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));

        if (!isEventOwner(event, currentUserId) && !isAdmin) {
            throw new AccessDeniedException("You do not have permission to schedule shows for this event");
        }

        if (event.getStatus() == Event.EventStatus.CANCELLED || event.getStatus() == Event.EventStatus.COMPLETED) {
            throw new InvalidStateTransitionException("Cannot schedule shows for event in status: " + event.getStatus());
        }

        Venue venue = venueRepository.findById(request.venueId())
                .orElseThrow(() -> new ResourceNotFoundException("Venue not found with id: " + request.venueId()));

        if (!request.endsAt().isAfter(request.startsAt())) {
            throw new BadRequestException("Show end time must be strictly after start time");
        }

        if (!request.startsAt().isAfter(Instant.now())) {
            throw new BadRequestException("Show start time must be in the future");
        }

        boolean hasConflict = showRepository.existsOverlappingShow(
                request.venueId(),
                request.startsAt(),
                request.endsAt(),
                Show.ShowStatus.CANCELLED,
                Event.EventStatus.CANCELLED
        );

        if (hasConflict) {
            throw new DuplicateResourceException("Venue is already booked for an overlapping show during the requested time window");
        }

        Show show = new Show(event, venue, request.startsAt(), request.endsAt());
        Show saved = showRepository.save(show);
        return ShowResponse.fromEntity(saved);
    }

    public List<ShowResponse> getShowsForEvent(Long eventId, Long currentUserId, boolean isAdmin) {
        Event event = eventRepository.findById(eventId).orElse(null);

        if (event == null) {
            if (currentUserId == null) {
                throw new AuthenticationCredentialsNotFoundException("Authentication is required to access this resource");
            }
            throw new ResourceNotFoundException("Event not found with id: " + eventId);
        }

        if (event.getStatus() == Event.EventStatus.PUBLISHED) {
            return showRepository.findByEvent_EventIdAndStatusOrderByStartsAtAscShowIdAsc(eventId, Show.ShowStatus.SCHEDULED)
                    .stream()
                    .map(ShowResponse::fromEntity)
                    .toList();
        }

        if (currentUserId == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication is required to access this resource");
        }

        if (!isEventOwner(event, currentUserId) && !isAdmin) {
            throw new ResourceNotFoundException("Event not found with id: " + eventId);
        }

        return showRepository.findByEvent_EventIdOrderByStartsAtAscShowIdAsc(eventId)
                .stream()
                .map(ShowResponse::fromEntity)
                .toList();
    }

    @Transactional
    public ShowResponse cancelShow(Long showId, Long currentUserId, boolean isAdmin) {
        Show show = showRepository.findByIdWithLock(showId)
                .orElseThrow(() -> new ResourceNotFoundException("Show not found with id: " + showId));

        Event event = show.getEvent();
        if (!isEventOwner(event, currentUserId) && !isAdmin) {
            throw new AccessDeniedException("You do not have permission to cancel this show");
        }

        if (show.getStatus() == Show.ShowStatus.CANCELLED || show.getStatus() == Show.ShowStatus.COMPLETED) {
            throw new InvalidStateTransitionException("Cannot cancel show in status: " + show.getStatus());
        }

        if (event != null
                && event.getStatus() == Event.EventStatus.PUBLISHED
                && show.getStatus() == Show.ShowStatus.SCHEDULED
                && showRepository.countByEvent_EventIdAndStatus(event.getEventId(), Show.ShowStatus.SCHEDULED) <= 1) {
            throw new InvalidStateTransitionException(
                    "Cannot cancel the last scheduled show of a published event; cancel the event instead");
        }

        bookingExpirationService.releaseHoldsOrRejectConfirmedForShows(
                List.of(showId),
                "Cannot cancel show because confirmed bookings exist"
        );

        show.setStatus(Show.ShowStatus.CANCELLED);
        Show saved = showRepository.save(show);
        return ShowResponse.fromEntity(saved);
    }

    private boolean isEventOwner(Event event, Long currentUserId) {
        return currentUserId != null
                && event != null
                && event.getOrganizer() != null
                && event.getOrganizer().getUserId().equals(currentUserId);
    }
}
