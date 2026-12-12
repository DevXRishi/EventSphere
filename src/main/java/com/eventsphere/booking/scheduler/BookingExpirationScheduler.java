package com.eventsphere.booking.scheduler;

import com.eventsphere.booking.entity.Booking;
import com.eventsphere.booking.repository.BookingRepository;
import com.eventsphere.booking.service.BookingExpirationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class BookingExpirationScheduler {

    private static final Logger log = LoggerFactory.getLogger(BookingExpirationScheduler.class);

    private final BookingRepository bookingRepository;
    private final BookingExpirationService bookingExpirationService;
    private final Clock clock;
    private final int batchSize;

    public BookingExpirationScheduler(BookingRepository bookingRepository,
                                      BookingExpirationService bookingExpirationService,
                                      Clock clock,
                                      @Value("${eventsphere.booking.expiration.fixed-delay-ms:30000}") long fixedDelayMs,
                                      @Value("${eventsphere.booking.expiration.batch-size:100}") int batchSize) {
        if (fixedDelayMs <= 0) {
            throw new IllegalArgumentException("eventsphere.booking.expiration.fixed-delay-ms must be positive");
        }
        if (batchSize <= 0) {
            throw new IllegalArgumentException("eventsphere.booking.expiration.batch-size must be positive");
        }
        this.bookingRepository = bookingRepository;
        this.bookingExpirationService = bookingExpirationService;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${eventsphere.booking.expiration.fixed-delay-ms:30000}")
    public int expireOverdueBookings() {
        Instant cutoff = clock.instant();
        int expiredCount = 0;
        Set<Long> failedBookingIds = new HashSet<>();

        while (failedBookingIds.size() < batchSize) {
            List<Long> candidateIds = bookingRepository.findExpiredBookingIds(
                    Booking.BookingStatus.HELD,
                    cutoff,
                    PageRequest.of(0, batchSize)
            );
            if (candidateIds.isEmpty()) {
                break;
            }

            List<Long> batchIds = candidateIds.stream()
                    .filter(id -> !failedBookingIds.contains(id))
                    .toList();
            if (batchIds.isEmpty()) {
                break;
            }

            for (Long bookingId : batchIds) {
                try {
                    if (bookingExpirationService.expireBookingInNewTransaction(bookingId)) {
                        expiredCount++;
                    }
                } catch (RuntimeException ex) {
                    failedBookingIds.add(bookingId);
                    log.error("Failed to expire overdue bookingId={} during scheduled sweep: {} - {}",
                            bookingId, ex.getClass().getSimpleName(), ex.getMessage(), ex);
                }
            }

            if (candidateIds.size() < batchSize) {
                break;
            }
        }

        if (expiredCount > 0 || !failedBookingIds.isEmpty()) {
            log.info("Booking expiration sweep completed: expiredCount={}, failedCount={}",
                    expiredCount, failedBookingIds.size());
        }
        return expiredCount;
    }
}
