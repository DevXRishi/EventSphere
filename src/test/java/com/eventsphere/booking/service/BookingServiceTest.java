package com.eventsphere.booking.service;

import com.eventsphere.booking.dto.BookingItemRequest;
import com.eventsphere.booking.dto.BookingResponse;
import com.eventsphere.booking.dto.BookingSummaryResponse;
import com.eventsphere.booking.dto.CreateBookingRequest;
import com.eventsphere.booking.entity.Booking;
import com.eventsphere.booking.entity.BookingItem;
import com.eventsphere.booking.repository.BookingItemRepository;
import com.eventsphere.booking.repository.BookingRepository;
import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.common.response.PagedResponse;
import com.eventsphere.event.entity.Event;
import com.eventsphere.inventory.dto.ReservedTicket;
import com.eventsphere.inventory.dto.TicketQuantityRequest;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.inventory.service.InventoryReservationService;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.entity.ShowTicketType;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.venue.entity.Venue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private BookingItemRepository bookingItemRepository;

    @Mock
    private ShowRepository showRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TicketTypeRepository ticketTypeRepository;

    @Mock
    private InventoryReservationService inventoryReservationService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private BookingService bookingService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        BookingExpirationService bookingExpirationService = new BookingExpirationService(
                bookingRepository,
                bookingItemRepository,
                inventoryReservationService,
                fixedClock
        );
        bookingService = new BookingService(
                bookingRepository,
                bookingItemRepository,
                showRepository,
                userRepository,
                ticketTypeRepository,
                inventoryReservationService,
                bookingExpirationService,
                fixedClock,
                transactionManager,
                15,
                10
        );
    }

    private User buildUser(Long userId, boolean enabled) {
        User user = new User("Customer One", "cust@example.com", "hash", "999999");
        user.setUserId(userId);
        user.setEnabled(enabled);
        return user;
    }

    private Show buildShow(Long showId, Event.EventStatus eventStatus, Show.ShowStatus showStatus, Instant startsAt) {
        User org = buildUser(1L, true);
        Event event = new Event(org, null, "Tech Summit", "tech-summit", "Desc", null);
        event.setEventId(10L);
        event.setStatus(eventStatus);

        Venue venue = new Venue("Main Hall", "Road 1", "Nagpur", "MH", "India", "440001", 750, org);
        venue.setVenueId(20L);

        Show show = new Show(event, venue, startsAt, startsAt.plusSeconds(7200));
        show.setShowId(showId);
        show.setStatus(showStatus);
        return show;
    }

    @Test
    @DisplayName("Successful booking creation snapshots DB prices, calculates totals & 15-min expiry, and sets HELD status")
    void testCreateBookingSuccess() {
        User customer = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(86400));

        ShowTicketType gaRef = new ShowTicketType(show, "General Admission", null, new BigDecimal("549.00"), 200);
        gaRef.setTicketTypeId(33L);
        ShowTicketType vipRef = new ShowTicketType(show, "VIP", null, new BigDecimal("999.00"), 100);
        vipRef.setTicketTypeId(34L);

        when(userRepository.findById(5L)).thenReturn(Optional.of(customer));
        when(showRepository.findByIdWithLock(71L)).thenReturn(Optional.of(show));
        when(inventoryReservationService.reserveTickets(eq(71L), anyList())).thenReturn(List.of(
                new ReservedTicket(33L, "General Admission", new BigDecimal("549.00"), 2, new BigDecimal("1098.00")),
                new ReservedTicket(34L, "VIP", new BigDecimal("999.00"), 1, new BigDecimal("999.00"))
        ));
        when(ticketTypeRepository.getReferenceById(33L)).thenReturn(gaRef);
        when(ticketTypeRepository.getReferenceById(34L)).thenReturn(vipRef);
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> {
            Booking b = inv.getArgument(0);
            b.setBookingId(500L);
            return b;
        });
        when(bookingItemRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> {
            List<BookingItem> list = inv.getArgument(0);
            long id = 1L;
            for (BookingItem bi : list) {
                bi.setBookingItemId(id++);
            }
            return list;
        });

        CreateBookingRequest request = new CreateBookingRequest(71L, List.of(
                new BookingItemRequest(33L, 2),
                new BookingItemRequest(34L, 1)
        ));

        BookingResponse resp = bookingService.createBooking(request, 5L);

        assertEquals(500L, resp.bookingId());
        assertTrue(resp.bookingReference().startsWith("BK-"));
        assertEquals("HELD", resp.status());
        assertEquals("INR", resp.currency());
        assertEquals(new BigDecimal("2097.00"), resp.subtotal());
        assertEquals(new BigDecimal("2097.00"), resp.totalAmount());
        assertEquals(FIXED_NOW.plus(15, ChronoUnit.MINUTES), resp.expiresAt());
        assertEquals(2, resp.items().size());

        InOrder lockOrder = inOrder(showRepository, inventoryReservationService);
        lockOrder.verify(showRepository).findByIdWithLock(71L);
        lockOrder.verify(inventoryReservationService).reserveTickets(eq(71L), anyList());
    }

    @Test
    @DisplayName("Create booking retries cleanly when booking reference unique constraint collides")
    void testCreateBookingRetriesReferenceCollision() {
        User customer = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(86400));
        ShowTicketType gaRef = new ShowTicketType(show, "GA", null, new BigDecimal("500.00"), 100);
        gaRef.setTicketTypeId(33L);

        when(userRepository.findById(5L)).thenReturn(Optional.of(customer));
        when(showRepository.findByIdWithLock(71L)).thenReturn(Optional.of(show));
        when(inventoryReservationService.reserveTickets(eq(71L), anyList())).thenReturn(List.of(
                new ReservedTicket(33L, "GA", new BigDecimal("500.00"), 1, new BigDecimal("500.00"))
        ));
        when(ticketTypeRepository.getReferenceById(33L)).thenReturn(gaRef);
        when(bookingRepository.saveAndFlush(any(Booking.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint \"bookings_booking_reference_key\""))
                .thenAnswer(inv -> {
                    Booking b = inv.getArgument(0);
                    b.setBookingId(501L);
                    return b;
                });
        when(bookingItemRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> inv.getArgument(0));

        BookingResponse resp = bookingService.createBooking(
                new CreateBookingRequest(71L, List.of(new BookingItemRequest(33L, 1))), 5L);

        assertEquals(501L, resp.bookingId());
        verify(bookingRepository, times(2)).saveAndFlush(any(Booking.class));
    }

    @Test
    @DisplayName("Duplicate ticket type IDs in booking request reject with BadRequestException")
    void testCreateBookingRejectsDuplicateTicketTypeIds() {
        CreateBookingRequest request = new CreateBookingRequest(71L, List.of(
                new BookingItemRequest(33L, 1),
                new BookingItemRequest(33L, 2)
        ));

        assertThrows(BadRequestException.class, () -> bookingService.createBooking(request, 5L));
        verify(inventoryReservationService, never()).reserveTickets(any(), any());
    }

    @Test
    @DisplayName("Total requested tickets exceeding max 10 rejects with BadRequestException")
    void testCreateBookingRejectsExceedingMaxTickets() {
        CreateBookingRequest request = new CreateBookingRequest(71L, List.of(
                new BookingItemRequest(33L, 6),
                new BookingItemRequest(34L, 5)
        ));

        assertThrows(BadRequestException.class, () -> bookingService.createBooking(request, 5L));
        verify(inventoryReservationService, never()).reserveTickets(any(), any());
    }

    @Test
    @DisplayName("Disabled customer account rejects booking creation")
    void testCreateBookingRejectsDisabledCustomer() {
        User disabled = buildUser(5L, false);
        when(userRepository.findById(5L)).thenReturn(Optional.of(disabled));

        CreateBookingRequest request = new CreateBookingRequest(71L, List.of(new BookingItemRequest(33L, 1)));
        assertThrows(DisabledException.class, () -> bookingService.createBooking(request, 5L));
    }

    @Test
    @DisplayName("Unpublished event, cancelled show, and past show reject booking creation")
    void testCreateBookingRejectsInvalidEventAndShowStates() {
        User customer = buildUser(5L, true);
        when(userRepository.findById(5L)).thenReturn(Optional.of(customer));

        Show draftShow = buildShow(71L, Event.EventStatus.DRAFT, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));
        when(showRepository.findByIdWithLock(71L)).thenReturn(Optional.of(draftShow));
        assertThrows(InvalidStateTransitionException.class, () ->
                bookingService.createBooking(new CreateBookingRequest(71L, List.of(new BookingItemRequest(33L, 1))), 5L));

        Show cancelledShow = buildShow(72L, Event.EventStatus.PUBLISHED, Show.ShowStatus.CANCELLED, FIXED_NOW.plusSeconds(3600));
        when(showRepository.findByIdWithLock(72L)).thenReturn(Optional.of(cancelledShow));
        assertThrows(InvalidStateTransitionException.class, () ->
                bookingService.createBooking(new CreateBookingRequest(72L, List.of(new BookingItemRequest(33L, 1))), 5L));

        Show pastShow = buildShow(73L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.minusSeconds(60));
        when(showRepository.findByIdWithLock(73L)).thenReturn(Optional.of(pastShow));
        assertThrows(InvalidStateTransitionException.class, () ->
                bookingService.createBooking(new CreateBookingRequest(73L, List.of(new BookingItemRequest(33L, 1))), 5L));
    }

    @Test
    @DisplayName("Inventory reservation failure aborts booking creation without saving booking")
    void testCreateBookingAbortsWhenReservationFails() {
        User customer = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));

        when(userRepository.findById(5L)).thenReturn(Optional.of(customer));
        when(showRepository.findByIdWithLock(71L)).thenReturn(Optional.of(show));
        when(inventoryReservationService.reserveTickets(eq(71L), anyList()))
                .thenThrow(new InvalidStateTransitionException("Insufficient available tickets"));

        assertThrows(InvalidStateTransitionException.class, () ->
                bookingService.createBooking(new CreateBookingRequest(71L, List.of(new BookingItemRequest(33L, 2))), 5L));

        verify(bookingRepository, never()).saveAndFlush(any());
        verify(bookingItemRepository, never()).saveAllAndFlush(anyList());
    }

    @Test
    @DisplayName("Booking lookup enforces owner anti-enumeration (404) and allows ADMIN access")
    void testBookingOwnershipAndAdminReadAccess() {
        User owner = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));
        Booking booking = new Booking("BK-ABC123", owner, show, new BigDecimal("500.00"), new BigDecimal("500.00"), "INR", FIXED_NOW.plusSeconds(900));
        booking.setBookingId(100L);

        when(bookingRepository.findWithDetailsByBookingId(100L)).thenReturn(Optional.of(booking));
        when(bookingRepository.findWithDetailsByBookingReference("BK-ABC123")).thenReturn(Optional.of(booking));
        when(bookingItemRepository.findByBooking_BookingIdOrderByBookingItemIdAsc(100L)).thenReturn(List.of());

        assertThrows(ResourceNotFoundException.class, () -> bookingService.getBookingById(100L, 999L, false));
        assertThrows(ResourceNotFoundException.class, () -> bookingService.getBookingByReference("BK-ABC123", 999L, false));

        BookingResponse ownerView = bookingService.getBookingById(100L, 5L, false);
        BookingResponse adminView = bookingService.getBookingByReference("BK-ABC123", 999L, true);

        assertEquals(100L, ownerView.bookingId());
        assertEquals("BK-ABC123", adminView.bookingReference());
    }

    @Test
    @DisplayName("Customer booking history uses pagination and batch quantity aggregation")
    void testGetMyBookingsPaginated() {
        User owner = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));
        Booking booking = new Booking("BK-LIST1", owner, show, new BigDecimal("500.00"), new BigDecimal("500.00"), "INR", FIXED_NOW.plusSeconds(900));
        booking.setBookingId(201L);

        when(bookingRepository.findByCustomer_UserId(eq(5L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(booking)));
        when(bookingItemRepository.sumQuantityByBookingIds(List.of(201L)))
                .thenReturn(List.of(new BookingItemRepository.BookingItemQuantityProjection() {
                    @Override
                    public Long getBookingId() {
                        return 201L;
                    }

                    @Override
                    public int getTotalQuantity() {
                        return 3;
                    }
                }));

        PagedResponse<BookingSummaryResponse> page = bookingService.getMyBookings(5L, null, 0, 12);

        assertEquals(1, page.totalElements());
        assertEquals(3, page.content().get(0).totalTickets());
    }

    @Test
    @DisplayName("Cancel active HELD booking releases inventory once and transitions status to CANCELLED")
    void testCancelHeldBookingSuccess() {
        User owner = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));
        Booking booking = new Booking("BK-CANCEL1", owner, show, new BigDecimal("500.00"), new BigDecimal("500.00"), "INR", FIXED_NOW.plusSeconds(600));
        booking.setBookingId(300L);
        ShowTicketType type = new ShowTicketType(show, "GA", null, new BigDecimal("500.00"), 100);
        type.setTicketTypeId(33L);
        BookingItem item = new BookingItem(booking, show, type, 2, new BigDecimal("500.00"), new BigDecimal("1000.00"));

        when(bookingRepository.findByIdWithLock(300L)).thenReturn(Optional.of(booking));
        when(bookingItemRepository.findByBooking_BookingIdOrderByBookingItemIdAsc(300L)).thenReturn(List.of(item));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        BookingResponse resp = bookingService.cancelBooking(300L, 5L, false);

        assertEquals("CANCELLED", resp.status());
        verify(inventoryReservationService).releaseHeldTickets(71L, List.of(new TicketQuantityRequest(33L, 2)));

        assertThrows(InvalidStateTransitionException.class, () -> bookingService.cancelBooking(300L, 5L, false));
        verify(inventoryReservationService, times(1)).releaseHeldTickets(any(), any());
    }

    @Test
    @DisplayName("Cancelling an already expired HELD booking marks it EXPIRED and releases held inventory")
    void testCancelExpiredHoldTransitionsToExpired() {
        User owner = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));
        Booking booking = new Booking("BK-EXP1", owner, show, new BigDecimal("500.00"), new BigDecimal("500.00"), "INR", FIXED_NOW.minusSeconds(10));
        booking.setBookingId(301L);
        ShowTicketType type = new ShowTicketType(show, "GA", null, new BigDecimal("500.00"), 100);
        type.setTicketTypeId(33L);
        BookingItem item = new BookingItem(booking, show, type, 2, new BigDecimal("500.00"), new BigDecimal("1000.00"));

        when(bookingRepository.findByIdWithLock(301L)).thenReturn(Optional.of(booking));
        when(bookingItemRepository.findByBooking_BookingIdOrderByBookingItemIdAsc(301L)).thenReturn(List.of(item));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        BookingResponse resp = bookingService.cancelBooking(301L, 5L, false);

        assertEquals("EXPIRED", resp.status());
        verify(inventoryReservationService).releaseHeldTickets(71L, List.of(new TicketQuantityRequest(33L, 2)));
    }

    @Test
    @DisplayName("Cancelling a CONFIRMED booking rejects with InvalidStateTransitionException (409)")
    void testCancelConfirmedBookingRejected() {
        User owner = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));
        Booking booking = new Booking("BK-CONF1", owner, show, new BigDecimal("500.00"), new BigDecimal("500.00"), "INR", FIXED_NOW.plusSeconds(600));
        booking.setBookingId(302L);
        booking.setStatus(Booking.BookingStatus.CONFIRMED);

        when(bookingRepository.findByIdWithLock(302L)).thenReturn(Optional.of(booking));

        assertThrows(InvalidStateTransitionException.class, () -> bookingService.cancelBooking(302L, 5L, false));
        verify(inventoryReservationService, never()).releaseHeldTickets(any(), any());
    }

    @Test
    @DisplayName("Non-owner customer cannot cancel another customer's booking; Admin succeeds")
    void testCancelOwnershipAndAdminOverride() {
        User owner = buildUser(5L, true);
        Show show = buildShow(71L, Event.EventStatus.PUBLISHED, Show.ShowStatus.SCHEDULED, FIXED_NOW.plusSeconds(3600));
        Booking booking = new Booking("BK-OWN1", owner, show, new BigDecimal("500.00"), new BigDecimal("500.00"), "INR", FIXED_NOW.plusSeconds(600));
        booking.setBookingId(303L);

        when(bookingRepository.findByIdWithLock(303L)).thenReturn(Optional.of(booking));

        assertThrows(AccessDeniedException.class, () -> bookingService.cancelBooking(303L, 999L, false));

        when(bookingItemRepository.findByBooking_BookingIdOrderByBookingItemIdAsc(303L)).thenReturn(List.of());
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
        BookingResponse adminCancelled = bookingService.cancelBooking(303L, 999L, true);
        assertEquals("CANCELLED", adminCancelled.status());
    }
}
