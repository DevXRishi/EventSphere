package com.eventsphere.booking.service;

import com.eventsphere.booking.entity.Booking;
import com.eventsphere.booking.entity.BookingItem;
import com.eventsphere.booking.repository.BookingItemRepository;
import com.eventsphere.booking.repository.BookingRepository;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.event.entity.Event;
import com.eventsphere.inventory.dto.TicketQuantityRequest;
import com.eventsphere.inventory.service.InventoryReservationService;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.entity.ShowTicketType;
import com.eventsphere.user.entity.User;
import com.eventsphere.venue.entity.Venue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingExpirationServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private BookingItemRepository bookingItemRepository;

    @Mock
    private InventoryReservationService inventoryReservationService;

    private BookingExpirationService expirationService;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        expirationService = new BookingExpirationService(
                bookingRepository,
                bookingItemRepository,
                inventoryReservationService,
                clock
        );
    }

    private Show buildShow(Long showId) {
        User owner = new User("Org", "org@example.com", "hash", "111");
        owner.setUserId(1L);
        Event event = new Event(owner, null, "Summit", "summit", "Desc", null);
        event.setEventId(10L);
        event.setStatus(Event.EventStatus.PUBLISHED);
        Venue venue = new Venue("Hall", "Rd", "Nagpur", "MH", "India", "440001", 500, owner);
        venue.setVenueId(20L);
        Show show = new Show(event, venue, FIXED_NOW.plusSeconds(7200), FIXED_NOW.plusSeconds(10800));
        show.setShowId(showId);
        return show;
    }

    private Booking buildBooking(Long bookingId, Show show, Booking.BookingStatus status, Instant expiresAt) {
        User customer = new User("Cust", "cust@example.com", "hash", "222");
        customer.setUserId(5L);
        Booking booking = new Booking(
                "BK-" + bookingId,
                customer,
                show,
                new BigDecimal("500.00"),
                new BigDecimal("500.00"),
                "INR",
                expiresAt
        );
        booking.setBookingId(bookingId);
        booking.setStatus(status);
        return booking;
    }

    @Test
    @DisplayName("Overdue HELD booking (expiresAt == now) locks, releases inventory, transitions to EXPIRED")
    void testExpireOverdueHeldBookingAtBoundary() {
        Show show = buildShow(71L);
        Booking booking = buildBooking(100L, show, Booking.BookingStatus.HELD, FIXED_NOW);
        ShowTicketType type = new ShowTicketType(show, "GA", null, new BigDecimal("500.00"), 100);
        type.setTicketTypeId(33L);
        BookingItem item = new BookingItem(booking, show, type, 2, new BigDecimal("500.00"), new BigDecimal("1000.00"));

        when(bookingRepository.findByIdWithLock(100L)).thenReturn(Optional.of(booking));
        when(bookingItemRepository.findByBooking_BookingIdOrderByBookingItemIdAsc(100L)).thenReturn(List.of(item));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        boolean expired = expirationService.expireBookingInNewTransaction(100L);

        assertTrue(expired);
        assertEquals(Booking.BookingStatus.EXPIRED, booking.getStatus());

        InOrder order = inOrder(bookingRepository, inventoryReservationService);
        order.verify(bookingRepository).findByIdWithLock(100L);
        order.verify(inventoryReservationService).releaseHeldTickets(71L, List.of(new TicketQuantityRequest(33L, 2)));
        order.verify(bookingRepository).saveAndFlush(booking);
    }

    @Test
    @DisplayName("Unexpired HELD booking is skipped cleanly")
    void testUnexpiredHoldSkipped() {
        Show show = buildShow(71L);
        Booking booking = buildBooking(101L, show, Booking.BookingStatus.HELD, FIXED_NOW.plusSeconds(60));
        when(bookingRepository.findByIdWithLock(101L)).thenReturn(Optional.of(booking));

        boolean expired = expirationService.expireBookingInNewTransaction(101L);

        assertFalse(expired);
        assertEquals(Booking.BookingStatus.HELD, booking.getStatus());
        verify(inventoryReservationService, never()).releaseHeldTickets(any(), any());
        verify(bookingRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("CONFIRMED, CANCELLED, EXPIRED, and missing bookings never release inventory")
    void testNonHeldBookingsNeverReleaseInventory() {
        Show show = buildShow(71L);
        Booking confirmed = buildBooking(102L, show, Booking.BookingStatus.CONFIRMED, FIXED_NOW.minusSeconds(60));
        Booking cancelled = buildBooking(103L, show, Booking.BookingStatus.CANCELLED, FIXED_NOW.minusSeconds(60));
        Booking alreadyExpired = buildBooking(104L, show, Booking.BookingStatus.EXPIRED, FIXED_NOW.minusSeconds(60));

        when(bookingRepository.findByIdWithLock(102L)).thenReturn(Optional.of(confirmed));
        when(bookingRepository.findByIdWithLock(103L)).thenReturn(Optional.of(cancelled));
        when(bookingRepository.findByIdWithLock(104L)).thenReturn(Optional.of(alreadyExpired));
        when(bookingRepository.findByIdWithLock(999L)).thenReturn(Optional.empty());

        assertFalse(expirationService.expireBookingInNewTransaction(102L));
        assertFalse(expirationService.expireBookingInNewTransaction(103L));
        assertFalse(expirationService.expireBookingInNewTransaction(104L));
        assertFalse(expirationService.expireBookingInNewTransaction(999L));

        assertEquals(Booking.BookingStatus.CONFIRMED, confirmed.getStatus());
        verify(inventoryReservationService, never()).releaseHeldTickets(any(), any());
        verify(bookingRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Release failure aborts status update so REQUIRES_NEW rolls back atomically")
    void testReleaseFailurePreventsStatusSave() {
        Show show = buildShow(71L);
        Booking booking = buildBooking(105L, show, Booking.BookingStatus.HELD, FIXED_NOW.minusSeconds(5));
        ShowTicketType type = new ShowTicketType(show, "GA", null, new BigDecimal("500.00"), 100);
        type.setTicketTypeId(33L);
        BookingItem item = new BookingItem(booking, show, type, 2, new BigDecimal("500.00"), new BigDecimal("1000.00"));

        when(bookingRepository.findByIdWithLock(105L)).thenReturn(Optional.of(booking));
        when(bookingItemRepository.findByBooking_BookingIdOrderByBookingItemIdAsc(105L)).thenReturn(List.of(item));
        doThrow(new InvalidStateTransitionException("Cannot release"))
                .when(inventoryReservationService).releaseHeldTickets(eq(71L), anyList());

        assertThrows(InvalidStateTransitionException.class,
                () -> expirationService.expireBookingInNewTransaction(105L));
        verify(bookingRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Show/event cancellation rejects when any CONFIRMED booking exists without releasing holds")
    void testReleaseHoldsOrRejectConfirmedRejectsConfirmed() {
        Show show = buildShow(71L);
        Booking held = buildBooking(10L, show, Booking.BookingStatus.HELD, FIXED_NOW.plusSeconds(300));
        Booking confirmed = buildBooking(11L, show, Booking.BookingStatus.CONFIRMED, FIXED_NOW.minusSeconds(10));

        when(bookingRepository.findActiveByShowIdsOrderByBookingIdAscWithLock(
                List.of(71L),
                EnumSet.of(Booking.BookingStatus.HELD, Booking.BookingStatus.CONFIRMED)))
                .thenReturn(List.of(held, confirmed));

        assertThrows(InvalidStateTransitionException.class,
                () -> expirationService.releaseHoldsOrRejectConfirmedForShows(List.of(71L), "Confirmed exist"));

        assertEquals(Booking.BookingStatus.HELD, held.getStatus());
        verify(inventoryReservationService, never()).releaseHeldTickets(any(), any());
        verify(bookingRepository, never()).saveAllAndFlush(any());
    }

    @Test
    @DisplayName("Show/event cancellation releases HELD inventory across shows in ascending show order")
    void testReleaseHoldsAcrossMultipleShows() {
        Show s2 = buildShow(80L);
        Show s1 = buildShow(70L);
        Booking b1 = buildBooking(10L, s2, Booking.BookingStatus.HELD, FIXED_NOW.plusSeconds(300));
        Booking b2 = buildBooking(11L, s1, Booking.BookingStatus.HELD, FIXED_NOW.minusSeconds(10));

        ShowTicketType t1 = new ShowTicketType(s1, "GA1", null, new BigDecimal("500.00"), 100);
        t1.setTicketTypeId(31L);
        ShowTicketType t2 = new ShowTicketType(s2, "GA2", null, new BigDecimal("600.00"), 100);
        t2.setTicketTypeId(41L);

        BookingItem item1 = new BookingItem(b1, s2, t2, 2, new BigDecimal("600.00"), new BigDecimal("1200.00"));
        BookingItem item2 = new BookingItem(b2, s1, t1, 3, new BigDecimal("500.00"), new BigDecimal("1500.00"));

        when(bookingRepository.findActiveByShowIdsOrderByBookingIdAscWithLock(
                List.of(70L, 80L),
                EnumSet.of(Booking.BookingStatus.HELD, Booking.BookingStatus.CONFIRMED)))
                .thenReturn(List.of(b1, b2));
        when(bookingItemRepository.findByBooking_BookingIdInOrderByBooking_BookingIdAscBookingItemIdAsc(List.of(10L, 11L)))
                .thenReturn(List.of(item1, item2));

        int releasedCount = expirationService.releaseHoldsOrRejectConfirmedForShows(List.of(70L, 80L), "Conflict");

        assertEquals(2, releasedCount);
        assertEquals(Booking.BookingStatus.CANCELLED, b1.getStatus());
        assertEquals(Booking.BookingStatus.EXPIRED, b2.getStatus());

        InOrder order = inOrder(inventoryReservationService, bookingRepository);
        order.verify(inventoryReservationService).releaseHeldTickets(70L, List.of(new TicketQuantityRequest(31L, 3)));
        order.verify(inventoryReservationService).releaseHeldTickets(80L, List.of(new TicketQuantityRequest(41L, 2)));
        order.verify(bookingRepository).saveAllAndFlush(List.of(b1, b2));
    }
}
