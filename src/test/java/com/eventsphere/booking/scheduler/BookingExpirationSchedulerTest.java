package com.eventsphere.booking.scheduler;

import com.eventsphere.booking.entity.Booking;
import com.eventsphere.booking.repository.BookingRepository;
import com.eventsphere.booking.service.BookingExpirationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingExpirationSchedulerTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-15T10:00:00Z");
    private final Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private BookingExpirationService bookingExpirationService;

    @Test
    @DisplayName("Constructor validates positive scheduler interval and batch size")
    void testInvalidConfigRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new BookingExpirationScheduler(bookingRepository, bookingExpirationService, clock, 0, 100));
        assertThrows(IllegalArgumentException.class,
                () -> new BookingExpirationScheduler(bookingRepository, bookingExpirationService, clock, 30000, 0));
    }

    @Test
    @DisplayName("Empty expired query returns zero without touching expiration service")
    void testEmptySweep() {
        BookingExpirationScheduler scheduler =
                new BookingExpirationScheduler(bookingRepository, bookingExpirationService, clock, 30000, 50);

        when(bookingRepository.findExpiredBookingIds(Booking.BookingStatus.HELD, FIXED_NOW, PageRequest.of(0, 50)))
                .thenReturn(List.of());

        int count = scheduler.expireOverdueBookings();

        assertEquals(0, count);
        verify(bookingExpirationService, never()).expireBookingInNewTransaction(any());
    }

    @Test
    @DisplayName("Failure on one booking does not prevent processing remaining bookings or cause infinite retry loops")
    void testFailureIsolationAndNoInfiniteRetryLoop() {
        BookingExpirationScheduler scheduler =
                new BookingExpirationScheduler(bookingRepository, bookingExpirationService, clock, 30000, 2);

        when(bookingRepository.findExpiredBookingIds(Booking.BookingStatus.HELD, FIXED_NOW, PageRequest.of(0, 2)))
                .thenReturn(List.of(1L, 2L))
                .thenReturn(List.of(2L, 3L))
                .thenReturn(List.of(2L));

        when(bookingExpirationService.expireBookingInNewTransaction(1L)).thenReturn(true);
        when(bookingExpirationService.expireBookingInNewTransaction(2L)).thenThrow(new RuntimeException("Transient DB error"));
        when(bookingExpirationService.expireBookingInNewTransaction(3L)).thenReturn(true);

        int count = scheduler.expireOverdueBookings();

        assertEquals(2, count);
        verify(bookingExpirationService, times(1)).expireBookingInNewTransaction(1L);
        verify(bookingExpirationService, times(1)).expireBookingInNewTransaction(2L);
        verify(bookingExpirationService, times(1)).expireBookingInNewTransaction(3L);
    }

    @Test
    @DisplayName("Processes bounded batches until exhausted and ignores false idempotent skips in count")
    void testDrainsBoundedBatchesAndCountsOnlyTransitions() {
        BookingExpirationScheduler scheduler =
                new BookingExpirationScheduler(bookingRepository, bookingExpirationService, clock, 30000, 2);

        when(bookingRepository.findExpiredBookingIds(Booking.BookingStatus.HELD, FIXED_NOW, PageRequest.of(0, 2)))
                .thenReturn(List.of(10L, 11L))
                .thenReturn(List.of(12L));

        when(bookingExpirationService.expireBookingInNewTransaction(10L)).thenReturn(true);
        when(bookingExpirationService.expireBookingInNewTransaction(11L)).thenReturn(false);
        when(bookingExpirationService.expireBookingInNewTransaction(12L)).thenReturn(true);

        int count = scheduler.expireOverdueBookings();

        assertEquals(2, count);
    }
}
