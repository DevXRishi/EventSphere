package com.eventsphere.event.service;

import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.response.PagedResponse;
import com.eventsphere.event.dto.EventSummaryResponse;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.CategoryRepository;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EventDiscoveryServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-10T10:00:00Z");

    @Mock
    private EventRepository eventRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private ShowRepository showRepository;

    private EventDiscoveryService discoveryService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        discoveryService = new EventDiscoveryService(eventRepository, categoryRepository, showRepository, fixedClock);
    }

    @Test
    @DisplayName("Uses default pagination (page=0, size=12) and default sort (publishedAt DESC, eventId DESC)")
    @SuppressWarnings("unchecked")
    void discoverEvents_appliesDefaultsAndSecondarySort() {
        when(eventRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty(PageRequest.of(0, 12)));

        PagedResponse<EventSummaryResponse> result = discoveryService.discoverEvents(
                null, null, null, null, null, null, null, null, null, null);

        assertEquals(0, result.page());
        assertEquals(12, result.size());
        assertEquals(0L, result.totalElements());
        assertTrue(result.content().isEmpty());

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(eventRepository).findAll(any(Specification.class), pageableCaptor.capture());

        Pageable used = pageableCaptor.getValue();
        assertEquals(0, used.getPageNumber());
        assertEquals(12, used.getPageSize());

        Sort.Order primary = used.getSort().getOrderFor("publishedAt");
        Sort.Order secondary = used.getSort().getOrderFor("eventId");
        assertEquals(Sort.Direction.DESC, primary.getDirection());
        assertEquals(Sort.Direction.DESC, secondary.getDirection());

        // Empty page skips show batch queries
        verify(showRepository, never()).findNextShowAtByEventIds(any(), any(), any());
        verify(showRepository, never()).findDistinctCitiesByEventIds(any(), any());
    }

    @Test
    @DisplayName("Maps batch nextShowAt and deduplicates case-variant cities without per-event queries")
    @SuppressWarnings("unchecked")
    void discoverEvents_mapsBatchNextShowAndDeduplicatesCities() {
        User org = new User("Alice Org", "alice@example.com", "hash", null);
        org.setUserId(1L);
        Category cat = new Category("Music", "Concerts");
        cat.setCategoryId(2L);

        Event e1 = new Event(org, cat, "Jazz Fest", "jazz-fest", "Desc", "https://img/1.png");
        e1.setEventId(101L);
        e1.setStatus(Event.EventStatus.PUBLISHED);
        e1.setPublishedAt(FIXED_NOW.minusSeconds(1000));

        Event e2 = new Event(org, cat, "Past Show Event", "past-show", "Desc", null);
        e2.setEventId(102L);
        e2.setStatus(Event.EventStatus.PUBLISHED);
        e2.setPublishedAt(FIXED_NOW.minusSeconds(2000));

        Page<Event> page = new PageImpl<>(List.of(e1, e2));
        when(eventRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);

        Instant nextShowTime = FIXED_NOW.plusSeconds(86400);
        ShowRepository.EventNextShowProjection p1 = new ShowRepository.EventNextShowProjection() {
            @Override
            public Long getEventId() {
                return 101L;
            }

            @Override
            public Instant getNextShowAt() {
                return nextShowTime;
            }
        };

        when(showRepository.findNextShowAtByEventIds(eq(List.of(101L, 102L)), eq(Show.ShowStatus.SCHEDULED), eq(FIXED_NOW)))
                .thenReturn(List.of(p1));

        ShowRepository.EventCityProjection c1 = cityProjection(101L, "Nagpur");
        ShowRepository.EventCityProjection c2 = cityProjection(101L, "nagpur");
        ShowRepository.EventCityProjection c3 = cityProjection(101L, "Pune");
        when(showRepository.findDistinctCitiesByEventIds(eq(List.of(101L, 102L)), eq(Show.ShowStatus.SCHEDULED)))
                .thenReturn(List.of(c1, c2, c3));

        PagedResponse<EventSummaryResponse> response = discoveryService.discoverEvents(
                null, null, null, null, null, false, 0, 12, "title", "asc");

        assertEquals(2, response.content().size());

        EventSummaryResponse first = response.content().get(0);
        assertEquals(101L, first.eventId());
        assertEquals(nextShowTime, first.nextShowAt());
        assertEquals(List.of("Nagpur", "Pune"), first.cities());
        assertEquals("Alice Org", first.organizerName());

        EventSummaryResponse second = response.content().get(1);
        assertEquals(102L, second.eventId());
        assertNull(second.nextShowAt());
        assertTrue(second.cities().isEmpty());
    }

    @Test
    @DisplayName("Rejects invalid pagination, sort properties, date ranges, and missing/inactive categories")
    void discoverEvents_validationRejectsInvalidInputs() {
        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, null, null, null, null, null, -1, 12, null, null));

        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, null, null, null, null, null, 0, 0, null, null));

        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, null, null, null, null, null, 0, 101, null, null));

        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, null, null, null, null, null, 0, 12, "organizer.email", "DESC"));

        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, null, null, null, null, null, 0, 12, "title", "SIDEWAYS"));

        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, null, null, FIXED_NOW, FIXED_NOW, null, 0, 12, null, null));

        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, null, null, FIXED_NOW.plusSeconds(10), FIXED_NOW, null, 0, 12, null, null));

        when(categoryRepository.findById(999L)).thenReturn(Optional.empty());
        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, 999L, null, null, null, null, 0, 12, null, null));

        Category inactive = new Category("Archived", "Inactive");
        inactive.setCategoryId(55L);
        inactive.setActive(false);
        when(categoryRepository.findById(55L)).thenReturn(Optional.of(inactive));
        assertThrows(BadRequestException.class, () ->
                discoveryService.discoverEvents(null, 55L, null, null, null, null, 0, 12, null, null));
    }

    private ShowRepository.EventCityProjection cityProjection(Long eventId, String city) {
        return new ShowRepository.EventCityProjection() {
            @Override
            public Long getEventId() {
                return eventId;
            }

            @Override
            public String getCity() {
                return city;
            }
        };
    }
}
