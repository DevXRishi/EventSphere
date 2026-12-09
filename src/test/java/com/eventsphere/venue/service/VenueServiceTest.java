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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VenueServiceTest {

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ShowRepository showRepository;

    @Mock
    private TicketTypeRepository ticketTypeRepository;

    @InjectMocks
    private VenueService venueService;

    @Test
    @DisplayName("Create venue associates authenticated user as creator")
    void testCreateVenue() {
        User user = new User("Alice Organizer", "alice@example.com", "hash", "1234567890");
        user.setUserId(10L);

        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(venueRepository.save(any(Venue.class))).thenAnswer(invocation -> {
            Venue v = invocation.getArgument(0);
            v.setVenueId(100L);
            return v;
        });

        CreateVenueRequest request = new CreateVenueRequest(
                "Madison Square Garden",
                "4 Pennsylvania Plaza",
                "New York",
                "NY",
                "USA",
                "10001",
                20000
        );

        VenueResponse response = venueService.createVenue(request, 10L);

        assertNotNull(response);
        assertEquals(100L, response.venueId());
        assertEquals("Madison Square Garden", response.venueName());
        assertEquals("New York", response.city());
        assertEquals(10L, response.createdByUserId());
        assertEquals(20000, response.capacity());
    }

    @Test
    @DisplayName("Update venue succeeds when caller is creator")
    void testUpdateVenueByOwner() {
        User creator = new User("Alice Organizer", "alice@example.com", "hash", "1234567890");
        creator.setUserId(10L);

        Venue venue = new Venue("MSG", "Address 1", "New York", "NY", "USA", "10001", 10000, creator);
        venue.setVenueId(50L);

        when(venueRepository.findByIdWithLock(50L)).thenReturn(Optional.of(venue));
        when(venueRepository.saveAndFlush(any(Venue.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdateVenueRequest request = new UpdateVenueRequest(
                "MSG Renovated",
                "4 Pennsylvania Plaza",
                "New York",
                "NY",
                "USA",
                "10001",
                21000
        );

        VenueResponse updated = venueService.updateVenue(50L, request, 10L, false);

        assertEquals("MSG Renovated", updated.venueName());
        assertEquals(21000, updated.capacity());
    }

    @Test
    @DisplayName("Update venue succeeds when caller is admin even if not creator")
    void testUpdateVenueByAdmin() {
        User creator = new User("Alice Organizer", "alice@example.com", "hash", "1234567890");
        creator.setUserId(10L);

        Venue venue = new Venue("MSG", "Address 1", "New York", "NY", "USA", "10001", 10000, creator);
        venue.setVenueId(50L);

        when(venueRepository.findByIdWithLock(50L)).thenReturn(Optional.of(venue));
        when(venueRepository.saveAndFlush(any(Venue.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdateVenueRequest request = new UpdateVenueRequest(
                "MSG Admin Updated",
                "4 Pennsylvania Plaza",
                "New York",
                "NY",
                "USA",
                "10001",
                25000
        );

        VenueResponse updated = venueService.updateVenue(50L, request, 999L, true);

        assertEquals("MSG Admin Updated", updated.venueName());
        assertEquals(25000, updated.capacity());
    }

    @Test
    @DisplayName("Update venue throws AccessDeniedException when caller is neither owner nor admin")
    void testUpdateVenueUnauthorized() {
        User creator = new User("Alice Organizer", "alice@example.com", "hash", "1234567890");
        creator.setUserId(10L);

        Venue venue = new Venue("MSG", "Address 1", "New York", "NY", "USA", "10001", 10000, creator);
        venue.setVenueId(50L);

        when(venueRepository.findByIdWithLock(50L)).thenReturn(Optional.of(venue));

        UpdateVenueRequest request = new UpdateVenueRequest(
                "Hacked Venue",
                "Address",
                "City",
                "State",
                "Country",
                "00000",
                100
        );

        assertThrows(AccessDeniedException.class, () ->
                venueService.updateVenue(50L, request, 99L, false)
        );
    }

    @Test
    @DisplayName("Update system venue (null createdBy) throws AccessDeniedException for non-admin")
    void testUpdateSystemVenueNonAdmin() {
        Venue systemVenue = new Venue("National Stadium", "Main St", "Capital", "State", "Country", "11111", 50000, null);
        systemVenue.setVenueId(1L);

        when(venueRepository.findByIdWithLock(1L)).thenReturn(Optional.of(systemVenue));

        UpdateVenueRequest request = new UpdateVenueRequest(
                "Modified Stadium",
                "Main St",
                "Capital",
                "State",
                "Country",
                "11111",
                55000
        );

        assertThrows(AccessDeniedException.class, () ->
                venueService.updateVenue(1L, request, 10L, false)
        );
    }

    @Test
    @DisplayName("Get venue by non-existent ID throws ResourceNotFoundException")
    void testGetVenueNotFound() {
        when(venueRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> venueService.getVenueById(999L));
    }

    @Test
    @DisplayName("Reduce venue capacity succeeds when all relevant shows allocate <= new capacity")
    void testReduceCapacityWithinAllocationsSucceeds() {
        User owner = new User("Alice Organizer", "alice@example.com", "hash", "1234567890");
        owner.setUserId(10L);

        Venue venue = new Venue("Hall", "Address 1", "Nagpur", "MH", "India", "440001", 1000, owner);
        venue.setVenueId(50L);

        Show s1 = new Show(null, venue, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        s1.setShowId(101L);
        Show s2 = new Show(null, venue, Instant.now().plusSeconds(10800), Instant.now().plusSeconds(14400));
        s2.setShowId(102L);

        TicketTypeRepository.ShowAllocatedQuantityProjection p1 = projection(101L, 300L);
        TicketTypeRepository.ShowAllocatedQuantityProjection p2 = projection(102L, 500L);

        when(venueRepository.findByIdWithLock(50L)).thenReturn(Optional.of(venue));
        when(showRepository.findRelevantShowsByVenueIdOrderByShowIdAscWithLock(
                50L, Show.ShowStatus.CANCELLED, Event.EventStatus.CANCELLED))
                .thenReturn(List.of(s1, s2));
        when(ticketTypeRepository.sumTotalQuantityByShowIds(List.of(101L, 102L)))
                .thenReturn(List.of(p1, p2));
        when(venueRepository.saveAndFlush(any(Venue.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateVenueRequest request = new UpdateVenueRequest(
                "Hall", "Address 1", "Nagpur", "MH", "India", "440001", 500);

        VenueResponse updated = venueService.updateVenue(50L, request, 10L, false);

        assertEquals(500, updated.capacity());

        InOrder order = inOrder(venueRepository, showRepository, ticketTypeRepository);
        order.verify(venueRepository).findByIdWithLock(50L);
        order.verify(showRepository).findRelevantShowsByVenueIdOrderByShowIdAscWithLock(
                50L, Show.ShowStatus.CANCELLED, Event.EventStatus.CANCELLED);
        order.verify(ticketTypeRepository).sumTotalQuantityByShowIds(List.of(101L, 102L));
    }

    @Test
    @DisplayName("Reduce venue capacity below existing show allocation rejects with InvalidStateTransitionException")
    void testReduceCapacityBelowExistingAllocationThrowsConflict() {
        User owner = new User("Alice Organizer", "alice@example.com", "hash", "1234567890");
        owner.setUserId(10L);

        Venue venue = new Venue("Hall", "Address 1", "Nagpur", "MH", "India", "440001", 1000, owner);
        venue.setVenueId(50L);

        Show s1 = new Show(null, venue, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        s1.setShowId(101L);
        Show s2 = new Show(null, venue, Instant.now().plusSeconds(10800), Instant.now().plusSeconds(14400));
        s2.setShowId(102L);

        TicketTypeRepository.ShowAllocatedQuantityProjection p1 = projection(101L, 200L);
        TicketTypeRepository.ShowAllocatedQuantityProjection p2 = projection(102L, 650L);

        when(venueRepository.findByIdWithLock(50L)).thenReturn(Optional.of(venue));
        when(showRepository.findRelevantShowsByVenueIdOrderByShowIdAscWithLock(
                50L, Show.ShowStatus.CANCELLED, Event.EventStatus.CANCELLED))
                .thenReturn(List.of(s1, s2));
        when(ticketTypeRepository.sumTotalQuantityByShowIds(List.of(101L, 102L)))
                .thenReturn(List.of(p1, p2));

        UpdateVenueRequest request = new UpdateVenueRequest(
                "Hall", "Address 1", "Nagpur", "MH", "India", "440001", 500);

        assertThrows(InvalidStateTransitionException.class, () ->
                venueService.updateVenue(50L, request, 10L, false));

        verify(venueRepository, never()).saveAndFlush(any(Venue.class));
    }

    private TicketTypeRepository.ShowAllocatedQuantityProjection projection(Long showId, long totalAllocated) {
        return new TicketTypeRepository.ShowAllocatedQuantityProjection() {
            @Override
            public Long getShowId() {
                return showId;
            }

            @Override
            public long getTotalAllocated() {
                return totalAllocated;
            }
        };
    }
}
