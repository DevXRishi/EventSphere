package com.eventsphere.show.service;

import com.eventsphere.booking.service.BookingExpirationService;
import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.show.dto.CreateShowRequest;
import com.eventsphere.show.dto.ShowResponse;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.User;
import com.eventsphere.venue.entity.Venue;
import com.eventsphere.venue.repository.VenueRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShowServiceTest {

    @Mock
    private ShowRepository showRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private BookingExpirationService bookingExpirationService;

    @InjectMocks
    private ShowService showService;

    @Test
    @DisplayName("Create show succeeds with valid future interval and no venue conflict")
    void testCreateShowSuccess() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Category category = new Category("Music", "Live shows");
        category.setCategoryId(1L);

        Event event = new Event(organizer, category, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);

        Venue venue = new Venue("Stadium", "Road 1", "City", "State", "Country", "12345", 5000, organizer);
        venue.setVenueId(200L);

        Instant startsAt = Instant.now().plusSeconds(7200);
        Instant endsAt = startsAt.plusSeconds(7200);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));
        when(venueRepository.findById(200L)).thenReturn(Optional.of(venue));
        when(showRepository.existsOverlappingShow(
                eq(200L), eq(startsAt), eq(endsAt), eq(Show.ShowStatus.CANCELLED), eq(Event.EventStatus.CANCELLED)))
                .thenReturn(false);
        when(showRepository.save(any(Show.class))).thenAnswer(invocation -> {
            Show s = invocation.getArgument(0);
            s.setShowId(500L);
            return s;
        });

        CreateShowRequest request = new CreateShowRequest(200L, startsAt, endsAt);
        ShowResponse response = showService.createShow(50L, request, 10L, false);

        assertNotNull(response);
        assertEquals(500L, response.showId());
        assertEquals("SCHEDULED", response.status());
        assertEquals(50L, response.eventId());
        assertEquals(200L, response.venueId());
    }

    @Test
    @DisplayName("Create show fails with BadRequestException when endsAt <= startsAt")
    void testInvalidTimeWindow() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);

        Venue venue = new Venue("Stadium", "Road 1", "City", "State", "Country", "12345", 5000, organizer);
        venue.setVenueId(200L);

        Instant startsAt = Instant.now().plusSeconds(7200);
        Instant endsAt = startsAt.minusSeconds(10);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));
        when(venueRepository.findById(200L)).thenReturn(Optional.of(venue));

        CreateShowRequest request = new CreateShowRequest(200L, startsAt, endsAt);

        assertThrows(BadRequestException.class, () ->
                showService.createShow(50L, request, 10L, false)
        );
    }

    @Test
    @DisplayName("Create show fails with BadRequestException when startsAt is in past")
    void testPastStartTime() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);

        Venue venue = new Venue("Stadium", "Road 1", "City", "State", "Country", "12345", 5000, organizer);
        venue.setVenueId(200L);

        Instant startsAt = Instant.now().minusSeconds(3600);
        Instant endsAt = Instant.now().plusSeconds(3600);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));
        when(venueRepository.findById(200L)).thenReturn(Optional.of(venue));

        CreateShowRequest request = new CreateShowRequest(200L, startsAt, endsAt);

        assertThrows(BadRequestException.class, () ->
                showService.createShow(50L, request, 10L, false)
        );
    }

    @Test
    @DisplayName("Create show fails with DuplicateResourceException when venue has overlapping show")
    void testVenueOverlapConflict() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);

        Venue venue = new Venue("Stadium", "Road 1", "City", "State", "Country", "12345", 5000, organizer);
        venue.setVenueId(200L);

        Instant startsAt = Instant.now().plusSeconds(7200);
        Instant endsAt = startsAt.plusSeconds(7200);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));
        when(venueRepository.findById(200L)).thenReturn(Optional.of(venue));
        when(showRepository.existsOverlappingShow(
                eq(200L), eq(startsAt), eq(endsAt), eq(Show.ShowStatus.CANCELLED), eq(Event.EventStatus.CANCELLED)))
                .thenReturn(true);

        CreateShowRequest request = new CreateShowRequest(200L, startsAt, endsAt);

        assertThrows(DuplicateResourceException.class, () ->
                showService.createShow(50L, request, 10L, false)
        );
    }

    @Test
    @DisplayName("Create show fails with InvalidStateTransitionException on cancelled event")
    void testCreateShowOnCancelledEvent() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.CANCELLED);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));

        CreateShowRequest request = new CreateShowRequest(200L, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));

        assertThrows(InvalidStateTransitionException.class, () ->
                showService.createShow(50L, request, 10L, false)
        );
    }

    @Test
    @DisplayName("Get shows for draft event unauthenticated throws AuthenticationCredentialsNotFoundException (401)")
    void testGetShowsForDraftEventUnauthenticated() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Draft Night", "draft-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.DRAFT);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));

        assertThrows(AuthenticationCredentialsNotFoundException.class, () ->
                showService.getShowsForEvent(50L, null, false)
        );
    }

    @Test
    @DisplayName("Get shows for draft event by unauthorized customer throws ResourceNotFoundException (404)")
    void testGetShowsForDraftEventUnauthorizedCustomer() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Draft Night", "draft-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.DRAFT);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));

        assertThrows(ResourceNotFoundException.class, () ->
                showService.getShowsForEvent(50L, 999L, false)
        );
    }

    @Test
    @DisplayName("Cancel show transitions status to CANCELLED when event is DRAFT")
    void testCancelShowSuccess() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.DRAFT);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(700L);
        show.setStatus(Show.ShowStatus.SCHEDULED);

        when(showRepository.findByIdWithLock(700L)).thenReturn(Optional.of(show));
        when(showRepository.save(any(Show.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ShowResponse response = showService.cancelShow(700L, 10L, false);

        assertEquals("CANCELLED", response.status());
        verify(bookingExpirationService).releaseHoldsOrRejectConfirmedForShows(
                eq(java.util.List.of(700L)), anyString());
    }

    @Test
    @DisplayName("Cancel last scheduled show of PUBLISHED event throws InvalidStateTransitionException")
    void testCancelLastScheduledShowOfPublishedEventRejected() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.PUBLISHED);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(700L);
        show.setStatus(Show.ShowStatus.SCHEDULED);

        when(showRepository.findByIdWithLock(700L)).thenReturn(Optional.of(show));
        when(showRepository.countByEvent_EventIdAndStatus(50L, Show.ShowStatus.SCHEDULED)).thenReturn(1L);

        assertThrows(InvalidStateTransitionException.class, () ->
                showService.cancelShow(700L, 10L, false)
        );
    }

    @Test
    @DisplayName("Cancel one show of PUBLISHED event succeeds when another scheduled show remains")
    void testCancelOneShowOfPublishedEventWithMultipleShowsSucceeds() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.PUBLISHED);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(700L);
        show.setStatus(Show.ShowStatus.SCHEDULED);

        when(showRepository.findByIdWithLock(700L)).thenReturn(Optional.of(show));
        when(showRepository.countByEvent_EventIdAndStatus(50L, Show.ShowStatus.SCHEDULED)).thenReturn(2L);
        when(showRepository.save(any(Show.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ShowResponse response = showService.cancelShow(700L, 10L, false);

        assertEquals("CANCELLED", response.status());
        verify(bookingExpirationService).releaseHoldsOrRejectConfirmedForShows(
                eq(java.util.List.of(700L)), anyString());
    }

    @Test
    @DisplayName("Cancel already cancelled show throws InvalidStateTransitionException")
    void testCancelAlreadyCancelledShowRejected() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(700L);
        show.setStatus(Show.ShowStatus.CANCELLED);

        when(showRepository.findByIdWithLock(700L)).thenReturn(Optional.of(show));

        assertThrows(InvalidStateTransitionException.class, () ->
                showService.cancelShow(700L, 10L, false)
        );
    }

    @Test
    @DisplayName("Cancel show throws AccessDeniedException when caller is not event owner")
    void testCancelShowUnauthorized() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(700L);

        when(showRepository.findByIdWithLock(700L)).thenReturn(Optional.of(show));

        assertThrows(AccessDeniedException.class, () ->
                showService.cancelShow(700L, 999L, false)
        );
    }

    @Test
    @DisplayName("Cancel show rejects cancellation with 409 conflict when confirmed bookings exist")
    void testCancelShowRejectedWhenConfirmedBookingsExist() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.DRAFT);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(700L);
        show.setStatus(Show.ShowStatus.SCHEDULED);

        when(showRepository.findByIdWithLock(700L)).thenReturn(Optional.of(show));
        doThrow(new InvalidStateTransitionException("Cannot cancel show because confirmed bookings exist"))
                .when(bookingExpirationService)
                .releaseHoldsOrRejectConfirmedForShows(eq(java.util.List.of(700L)), anyString());

        assertThrows(InvalidStateTransitionException.class, () ->
                showService.cancelShow(700L, 10L, false)
        );
    }

    @Test
    @DisplayName("Get shows for published event returns scheduled shows in deterministic chronological order")
    void testGetShowsForPublishedEventDeterministicOrder() {
        User organizer = new User("Alice", "alice@example.com", "hash", "123");
        organizer.setUserId(10L);

        Event event = new Event(organizer, null, "Rock Night", "rock-night", "Desc", null);
        event.setEventId(50L);
        event.setStatus(Event.EventStatus.PUBLISHED);

        Venue venue = new Venue("Stadium", "Road 1", "Nagpur", "MH", "India", "440001", 5000, organizer);
        venue.setVenueId(200L);

        Instant t1 = Instant.now().plusSeconds(3600);
        Instant t2 = Instant.now().plusSeconds(7200);
        Show s1 = new Show(event, venue, t1, t1.plusSeconds(1800));
        s1.setShowId(1L);
        Show s2 = new Show(event, venue, t2, t2.plusSeconds(1800));
        s2.setShowId(2L);

        when(eventRepository.findById(50L)).thenReturn(Optional.of(event));
        when(showRepository.findByEvent_EventIdAndStatusOrderByStartsAtAscShowIdAsc(50L, Show.ShowStatus.SCHEDULED))
                .thenReturn(java.util.List.of(s1, s2));

        java.util.List<ShowResponse> shows = showService.getShowsForEvent(50L, null, false);

        assertEquals(2, shows.size());
        assertEquals(1L, shows.get(0).showId());
        assertEquals(2L, shows.get(1).showId());
        assertEquals("Nagpur", shows.get(0).venueCity());
    }
}
