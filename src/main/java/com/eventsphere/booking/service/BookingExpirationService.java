package com.eventsphere.booking.service;

import com.eventsphere.booking.entity.Booking;
import com.eventsphere.booking.entity.BookingItem;
import com.eventsphere.booking.repository.BookingItemRepository;
import com.eventsphere.booking.repository.BookingRepository;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.inventory.dto.TicketQuantityRequest;
import com.eventsphere.inventory.service.InventoryReservationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

@Service
public class BookingExpirationService {

    private final BookingRepository bookingRepository;
    private final BookingItemRepository bookingItemRepository;
    private final InventoryReservationService inventoryReservationService;
    private final Clock clock;

    public BookingExpirationService(BookingRepository bookingRepository,
                                    BookingItemRepository bookingItemRepository,
                                    InventoryReservationService inventoryReservationService,
                                    Clock clock) {
        this.bookingRepository = bookingRepository;
        this.bookingItemRepository = bookingItemRepository;
        this.inventoryReservationService = inventoryReservationService;
        this.clock = clock;
    }

    /**
     * Expires a single overdue HELD booking inside an independent REQUIRES_NEW transaction.
     * Re-checks booking status and expiry after acquiring a pessimistic row lock so concurrent
     * cancellations, confirmations, or duplicate scheduler sweeps remain idempotent.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean expireBookingInNewTransaction(Long bookingId) {
        if (bookingId == null) {
            return false;
        }

        Booking booking = bookingRepository.findByIdWithLock(bookingId).orElse(null);
        if (booking == null || booking.getStatus() != Booking.BookingStatus.HELD) {
            return false;
        }

        Instant now = clock.instant();
        if (booking.getExpiresAt() == null || booking.getExpiresAt().isAfter(now)) {
            return false;
        }

        releaseHeldInventoryForBooking(booking);
        booking.setStatus(Booking.BookingStatus.EXPIRED);
        bookingRepository.saveAndFlush(booking);
        return true;
    }

    /**
     * Releases held ticket inventory for an already-locked HELD booking.
     */
    @Transactional
    public List<BookingItem> releaseHeldInventoryForBooking(Booking booking) {
        List<BookingItem> items = bookingItemRepository
                .findByBooking_BookingIdOrderByBookingItemIdAsc(booking.getBookingId());

        List<TicketQuantityRequest> releaseRequests = items.stream()
                .map(item -> new TicketQuantityRequest(
                        item.getTicketType().getTicketTypeId(),
                        item.getQuantity()))
                .toList();

        if (!releaseRequests.isEmpty()) {
            inventoryReservationService.releaseHeldTickets(booking.getShow().getShowId(), releaseRequests);
        }

        return items;
    }

    /**
     * Locks active (HELD and CONFIRMED) bookings across the caller-locked shows in ascending
     * booking ID order. Rejects cancellation if any CONFIRMED booking exists, and atomically
     * releases held inventory while transitioning remaining HELD bookings to EXPIRED or CANCELLED.
     */
    @Transactional
    public int releaseHoldsOrRejectConfirmedForShows(List<Long> showIds, String confirmedConflictMessage) {
        if (showIds == null || showIds.isEmpty()) {
            return 0;
        }

        List<Booking> activeBookings = bookingRepository.findActiveByShowIdsOrderByBookingIdAscWithLock(
                showIds,
                EnumSet.of(Booking.BookingStatus.HELD, Booking.BookingStatus.CONFIRMED)
        );
        if (activeBookings.isEmpty()) {
            return 0;
        }

        boolean hasConfirmedBooking = activeBookings.stream()
                .anyMatch(booking -> booking.getStatus() == Booking.BookingStatus.CONFIRMED);
        if (hasConfirmedBooking) {
            throw new InvalidStateTransitionException(confirmedConflictMessage);
        }

        Map<Long, Long> showIdByBookingId = new HashMap<>(activeBookings.size());
        List<Long> heldBookingIds = new ArrayList<>(activeBookings.size());
        for (Booking booking : activeBookings) {
            heldBookingIds.add(booking.getBookingId());
            showIdByBookingId.put(booking.getBookingId(), booking.getShow().getShowId());
        }

        List<BookingItem> items = bookingItemRepository
                .findByBooking_BookingIdInOrderByBooking_BookingIdAscBookingItemIdAsc(heldBookingIds);

        NavigableMap<Long, List<TicketQuantityRequest>> releaseRequestsByShowId = new TreeMap<>();
        for (BookingItem item : items) {
            Long showId = showIdByBookingId.get(item.getBooking().getBookingId());
            releaseRequestsByShowId
                    .computeIfAbsent(showId, ignored -> new ArrayList<>())
                    .add(new TicketQuantityRequest(
                            item.getTicketType().getTicketTypeId(),
                            item.getQuantity()));
        }

        for (Map.Entry<Long, List<TicketQuantityRequest>> entry : releaseRequestsByShowId.entrySet()) {
            inventoryReservationService.releaseHeldTickets(entry.getKey(), entry.getValue());
        }

        Instant now = clock.instant();
        for (Booking booking : activeBookings) {
            boolean isExpired = booking.getExpiresAt() != null && !booking.getExpiresAt().isAfter(now);
            booking.setStatus(isExpired ? Booking.BookingStatus.EXPIRED : Booking.BookingStatus.CANCELLED);
        }

        bookingRepository.saveAllAndFlush(activeBookings);
        return activeBookings.size();
    }
}
