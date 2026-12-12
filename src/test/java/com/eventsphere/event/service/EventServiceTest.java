package com.eventsphere.event.service;

import com.eventsphere.booking.service.BookingExpirationService;
import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.dto.CreateEventRequest;
import com.eventsphere.event.dto.EventResponse;
import com.eventsphere.event.dto.UpdateEventRequest;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.CategoryRepository;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.venue.entity.Venue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EventServiceTest {

    @Mock
    private EventRepository eventRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ShowRepository showRepository;

    @Mock
    private BookingExpirationService bookingExpirationService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private EventService eventService;

    @Test
    @DisplayName("Create event defaults to DRAFT status and generates slug")
    void testCreateEventDraftStatus() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        when(userRepository.findById(20L)).thenReturn(Optional.of(organizer));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        when(eventRepository.existsBySlug("cloud-native-summit-2026")).thenReturn(false);
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(invocation -> {
            Event e = invocation.getArgument(0);
            e.setEventId(101L);
            return e;
        });

        CreateEventRequest request = new CreateEventRequest(
                3L,
                "Cloud Native Summit 2026",
                "Deep dive into cloud architecture",
                "https://example.com/banner.jpg"
        );

        EventResponse response = eventService.createEvent(request, 20L);

        assertNotNull(response);
        assertEquals(101L, response.eventId());
        assertEquals("DRAFT", response.status());
        assertEquals("cloud-native-summit-2026", response.slug());
        assertEquals(20L, response.organizerId());
        assertEquals(3L, response.categoryId());
    }

    @Test
    @DisplayName("Create event rejects inactive category with BadRequestException")
    void testCreateEventRejectsInactiveCategory() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Legacy", "Archived category");
        category.setCategoryId(9L);
        category.setActive(false);

        when(userRepository.findById(20L)).thenReturn(Optional.of(organizer));
        when(categoryRepository.findById(9L)).thenReturn(Optional.of(category));

        CreateEventRequest request = new CreateEventRequest(9L, "New Event", "Desc", null);

        assertThrows(BadRequestException.class, () -> eventService.createEvent(request, 20L));
    }

    @Test
    @DisplayName("Create event handles slug collision by appending counter")
    void testSlugCollisionHandling() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        when(userRepository.findById(20L)).thenReturn(Optional.of(organizer));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        when(eventRepository.existsBySlug("ai-symposium-2026")).thenReturn(true);
        when(eventRepository.existsBySlug("ai-symposium-2026-1")).thenReturn(false);
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateEventRequest request = new CreateEventRequest(
                3L,
                "AI Symposium 2026",
                "Description",
                null
        );

        EventResponse response = eventService.createEvent(request, 20L);

        assertEquals("ai-symposium-2026-1", response.slug());
    }

    @Test
    @DisplayName("Create event retries with random suffix when concurrent slug constraint violation occurs")
    void testCreateEventRetriesSlugOnConcurrentViolation() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        when(userRepository.findById(20L)).thenReturn(Optional.of(organizer));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        when(eventRepository.existsBySlug("concurrent-summit")).thenReturn(false);
        when(eventRepository.saveAndFlush(any(Event.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint \"events_slug_key\""))
                .thenAnswer(invocation -> {
                    Event e = invocation.getArgument(0);
                    e.setEventId(105L);
                    return e;
                });

        CreateEventRequest request = new CreateEventRequest(3L, "Concurrent Summit", "Desc", null);
        EventResponse response = eventService.createEvent(request, 20L);

        assertNotNull(response);
        assertEquals(105L, response.eventId());
        assertTrue(response.slug().startsWith("concurrent-summit-"));
        assertNotEquals("concurrent-summit", response.slug());
        verify(eventRepository, times(2)).saveAndFlush(any(Event.class));
    }

    @Test
    @DisplayName("Draft event is hidden from non-owner customer with ResourceNotFoundException to prevent existence leakage")
    void testDraftEventHiddenFromCustomer() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Draft Tech Meetup", "draft-tech-meetup", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.DRAFT);

        when(eventRepository.findWithDetailsByEventId(200L)).thenReturn(Optional.of(event));

        assertThrows(ResourceNotFoundException.class, () ->
                eventService.getEventById(200L, 999L, false)
        );
    }

    @Test
    @DisplayName("Owner can view their own draft event")
    void testOwnerCanViewDraft() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Draft Tech Meetup", "draft-tech-meetup", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.DRAFT);

        when(eventRepository.findWithDetailsByEventId(200L)).thenReturn(Optional.of(event));

        EventResponse response = eventService.getEventById(200L, 20L, false);

        assertNotNull(response);
        assertEquals("DRAFT", response.status());
    }

    @Test
    @DisplayName("Anonymous caller receives 401 on draft and missing events, and 200 on published event by ID or slug")
    void testAnonymousVisibilityByIdAndSlug() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);
        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event draft = new Event(organizer, category, "Draft Event", "draft-event", "Desc", null);
        draft.setEventId(201L);
        draft.setStatus(Event.EventStatus.DRAFT);

        Event published = new Event(organizer, category, "Live Event", "live-event", "Desc", null);
        published.setEventId(202L);
        published.setStatus(Event.EventStatus.PUBLISHED);

        when(eventRepository.findWithDetailsByEventId(201L)).thenReturn(Optional.of(draft));
        when(eventRepository.findWithDetailsByEventId(999L)).thenReturn(Optional.empty());
        when(eventRepository.findWithDetailsByEventId(202L)).thenReturn(Optional.of(published));
        when(eventRepository.findWithDetailsBySlug("draft-event")).thenReturn(Optional.of(draft));
        when(eventRepository.findWithDetailsBySlug("missing-slug")).thenReturn(Optional.empty());
        when(eventRepository.findWithDetailsBySlug("live-event")).thenReturn(Optional.of(published));

        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> eventService.getEventById(201L, null, false));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> eventService.getEventById(999L, null, false));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> eventService.getEventBySlug("draft-event", null, false));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> eventService.getEventBySlug("missing-slug", null, false));

        assertEquals("live-event", eventService.getEventById(202L, null, false).slug());
        assertEquals(202L, eventService.getEventBySlug("live-event", null, false).eventId());
        assertThrows(ResourceNotFoundException.class, () -> eventService.getEventBySlug("draft-event", 999L, false));
        assertEquals("DRAFT", eventService.getEventBySlug("draft-event", 20L, false).status());
        assertEquals("DRAFT", eventService.getEventBySlug("draft-event", 888L, true).status());
    }

    @Test
    @DisplayName("Update event allows case-only title change without changing slug")
    void testUpdateEventCaseOnlyTitleChange() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "summer fest", "summer-fest", "Desc", null);
        event.setEventId(200L);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdateEventRequest request = new UpdateEventRequest(3L, "Summer Fest", "Desc", null);
        EventResponse response = eventService.updateEvent(200L, request, 20L, false);

        assertEquals("Summer Fest", response.title());
        assertEquals("summer-fest", response.slug());
    }

    @Test
    @DisplayName("Update event preserves slug when punctuation-only change keeps same base slug")
    void testUpdateEventPunctuationOnlyTitleChange() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Summer Fest", "summer-fest", "Desc", null);
        event.setEventId(200L);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdateEventRequest request = new UpdateEventRequest(3L, "Summer Fest!", "Desc", null);
        EventResponse response = eventService.updateEvent(200L, request, 20L, false);

        assertEquals("Summer Fest!", response.title());
        assertEquals("summer-fest", response.slug());
    }

    @Test
    @DisplayName("Update event preserves slug when whitespace normalization keeps same base slug")
    void testUpdateEventWhitespaceNormalization() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Summer Fest", "summer-fest", "Desc", null);
        event.setEventId(200L);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdateEventRequest request = new UpdateEventRequest(3L, "  Summer   Fest  ", "Desc", null);
        EventResponse response = eventService.updateEvent(200L, request, 20L, false);

        assertEquals("Summer   Fest", response.title());
        assertEquals("summer-fest", response.slug());
    }

    @Test
    @DisplayName("Update event generates new suffixed slug when another event already owns requested slug")
    void testUpdateEventTitleCollisionWithAnotherEvent() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Original Draft", "original-draft", "Desc", null);
        event.setEventId(200L);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        when(eventRepository.existsBySlugAndEventIdNot("autumn-jazz", 200L)).thenReturn(true);
        when(eventRepository.existsBySlugAndEventIdNot("autumn-jazz-1", 200L)).thenReturn(false);
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdateEventRequest request = new UpdateEventRequest(3L, "Autumn Jazz", "Updated Desc", null);
        EventResponse response = eventService.updateEvent(200L, request, 20L, false);

        assertEquals("Autumn Jazz", response.title());
        assertEquals("autumn-jazz-1", response.slug());
    }

    @Test
    @DisplayName("Update event rejects inactive category")
    void testUpdateEventRejectsInactiveCategory() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category activeCat = new Category("Technology", "Tech events");
        activeCat.setCategoryId(3L);

        Category inactiveCat = new Category("Retired", "Inactive");
        inactiveCat.setCategoryId(4L);
        inactiveCat.setActive(false);

        Event event = new Event(organizer, activeCat, "Draft Event", "draft-event", "Desc", null);
        event.setEventId(200L);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));
        when(categoryRepository.findById(4L)).thenReturn(Optional.of(inactiveCat));

        UpdateEventRequest request = new UpdateEventRequest(4L, "Draft Event", "Desc", null);

        assertThrows(BadRequestException.class, () -> eventService.updateEvent(200L, request, 20L, false));
    }

    @Test
    @DisplayName("Update event fails with InvalidStateTransitionException if not in DRAFT")
    void testUpdateNonDraftEventFails() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Published Event", "published-event", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.PUBLISHED);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));

        UpdateEventRequest request = new UpdateEventRequest(3L, "Updated Title", "New Desc", null);

        assertThrows(InvalidStateTransitionException.class, () ->
                eventService.updateEvent(200L, request, 20L, false)
        );
    }

    @Test
    @DisplayName("Update event throws AccessDeniedException when caller is neither owner nor admin")
    void testUpdateEventUnauthorized() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Draft Event", "draft-event", "Desc", null);
        event.setEventId(200L);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));

        UpdateEventRequest request = new UpdateEventRequest(3L, "Hacked", "Desc", null);

        assertThrows(AccessDeniedException.class, () ->
                eventService.updateEvent(200L, request, 999L, false)
        );
    }

    @Test
    @DisplayName("Publish event fails with InvalidStateTransitionException if no scheduled shows")
    void testPublishWithoutShowsFails() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Draft Event", "draft-event", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.DRAFT);

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));
        when(showRepository.findByEvent_EventIdAndStatus(200L, Show.ShowStatus.SCHEDULED)).thenReturn(List.of());

        assertThrows(InvalidStateTransitionException.class, () ->
                eventService.publishEvent(200L, 20L, false)
        );
    }

    @Test
    @DisplayName("Publish event succeeds when at least one scheduled show exists")
    void testPublishSuccess() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Venue venue = new Venue("Hall A", "Addr", "City", "State", "Country", "12345", 500, organizer);
        venue.setVenueId(1L);

        Event event = new Event(organizer, category, "Draft Event", "draft-event", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.DRAFT);

        Show show = new Show(event, venue, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));

        when(eventRepository.findById(200L)).thenReturn(Optional.of(event));
        when(showRepository.findByEvent_EventIdAndStatus(200L, Show.ShowStatus.SCHEDULED)).thenReturn(List.of(show));
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        EventResponse response = eventService.publishEvent(200L, 20L, false);

        assertEquals("PUBLISHED", response.status());
        assertNotNull(response.publishedAt());
    }

    @Test
    @DisplayName("Cancel event locks event and shows, releases holds, and transitions status to CANCELLED")
    void testCancelEventSuccess() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Live Event", "live-event", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.PUBLISHED);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(501L);

        when(eventRepository.findByIdWithLock(200L)).thenReturn(Optional.of(event));
        when(showRepository.findByEventIdOrderByShowIdAscWithLock(200L)).thenReturn(List.of(show));
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> invocation.getArgument(0));

        EventResponse response = eventService.cancelEvent(200L, 20L, false);

        assertEquals("CANCELLED", response.status());
        verify(bookingExpirationService).releaseHoldsOrRejectConfirmedForShows(eq(List.of(501L)), anyString());
    }

    @Test
    @DisplayName("Cancel event rejects cancellation when confirmed bookings exist")
    void testCancelEventRejectedWhenConfirmedBookingsExist() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Live Event", "live-event", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.PUBLISHED);

        Show show = new Show(event, null, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        show.setShowId(501L);

        when(eventRepository.findByIdWithLock(200L)).thenReturn(Optional.of(event));
        when(showRepository.findByEventIdOrderByShowIdAscWithLock(200L)).thenReturn(List.of(show));
        doThrow(new InvalidStateTransitionException("Cannot cancel event because confirmed bookings exist"))
                .when(bookingExpirationService)
                .releaseHoldsOrRejectConfirmedForShows(eq(List.of(501L)), anyString());

        assertThrows(InvalidStateTransitionException.class, () ->
                eventService.cancelEvent(200L, 20L, false)
        );
    }

    @Test
    @DisplayName("Cancel already cancelled event throws InvalidStateTransitionException")
    void testCancelAlreadyCancelledFails() {
        User organizer = new User("Bob Organizer", "bob@example.com", "hash", "111");
        organizer.setUserId(20L);

        Category category = new Category("Technology", "Tech events");
        category.setCategoryId(3L);

        Event event = new Event(organizer, category, "Dead Event", "dead-event", "Desc", null);
        event.setEventId(200L);
        event.setStatus(Event.EventStatus.CANCELLED);

        when(eventRepository.findByIdWithLock(200L)).thenReturn(Optional.of(event));

        assertThrows(InvalidStateTransitionException.class, () ->
                eventService.cancelEvent(200L, 20L, false)
        );
    }
}
