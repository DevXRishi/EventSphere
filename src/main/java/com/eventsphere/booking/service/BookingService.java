package com.eventsphere.booking.service;

import com.eventsphere.booking.dto.BookingItemRequest;
import com.eventsphere.booking.dto.BookingItemResponse;
import com.eventsphere.booking.dto.BookingResponse;
import com.eventsphere.booking.dto.BookingSummaryResponse;
import com.eventsphere.booking.dto.CreateBookingRequest;
import com.eventsphere.booking.entity.Booking;
import com.eventsphere.booking.entity.BookingItem;
import com.eventsphere.booking.repository.BookingItemRepository;
import com.eventsphere.booking.repository.BookingRepository;
import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.common.response.PagedResponse;
import com.eventsphere.event.entity.Event;
import com.eventsphere.inventory.dto.ReservedTicket;
import com.eventsphere.inventory.dto.TicketQuantityRequest;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.inventory.service.InventoryReservationService;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class BookingService {

    private static final int MAX_REFERENCE_ATTEMPTS = 5;
    private static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_CURRENCY = "INR";

    private final BookingRepository bookingRepository;
    private final BookingItemRepository bookingItemRepository;
    private final ShowRepository showRepository;
    private final UserRepository userRepository;
    private final TicketTypeRepository ticketTypeRepository;
    private final InventoryReservationService inventoryReservationService;
    private final BookingExpirationService bookingExpirationService;
    private final Clock clock;
    private final TransactionTemplate requiresNewTxTemplate;
    private final int holdDurationMinutes;
    private final int maxTicketsPerBooking;

    public BookingService(
            BookingRepository bookingRepository,
            BookingItemRepository bookingItemRepository,
            ShowRepository showRepository,
            UserRepository userRepository,
            TicketTypeRepository ticketTypeRepository,
            InventoryReservationService inventoryReservationService,
            BookingExpirationService bookingExpirationService,
            Clock clock,
            PlatformTransactionManager transactionManager,
            @Value("${eventsphere.booking.hold-duration-minutes:15}") int holdDurationMinutes,
            @Value("${eventsphere.booking.max-tickets-per-booking:10}") int maxTicketsPerBooking) {
        this.bookingRepository = bookingRepository;
        this.bookingItemRepository = bookingItemRepository;
        this.showRepository = showRepository;
        this.userRepository = userRepository;
        this.ticketTypeRepository = ticketTypeRepository;
        this.inventoryReservationService = inventoryReservationService;
        this.bookingExpirationService = bookingExpirationService;
        this.clock = clock;
        this.requiresNewTxTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.holdDurationMinutes = holdDurationMinutes;
        this.maxTicketsPerBooking = maxTicketsPerBooking;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BookingResponse createBooking(CreateBookingRequest request, Long currentUserId) {
        List<TicketQuantityRequest> ticketRequests = validateAndExtractTicketRequests(request);

        for (int attempt = 0; attempt < MAX_REFERENCE_ATTEMPTS; attempt++) {
            try {
                return requiresNewTxTemplate.execute(status ->
                        executeCreateBooking(request.showId(), ticketRequests, currentUserId));
            } catch (DataIntegrityViolationException ex) {
                if (!isBookingReferenceConstraintViolation(ex)) {
                    throw ex;
                }
                if (attempt == MAX_REFERENCE_ATTEMPTS - 1) {
                    throw new DuplicateResourceException("Unable to generate a unique booking reference");
                }
            }
        }
        throw new DuplicateResourceException("Unable to generate a unique booking reference");
    }

    public PagedResponse<BookingSummaryResponse> getMyBookings(
            Long currentUserId,
            Booking.BookingStatus status,
            int page,
            int size) {
        if (page < 0) {
            throw new BadRequestException("Page index must be zero or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("bookingId"))
        );

        Page<Booking> bookingsPage = (status == null)
                ? bookingRepository.findByCustomer_UserId(currentUserId, pageable)
                : bookingRepository.findByCustomer_UserIdAndStatus(currentUserId, status, pageable);

        if (bookingsPage.isEmpty()) {
            return PagedResponse.from(bookingsPage.map(b -> BookingSummaryResponse.fromEntity(b, 0)));
        }

        List<Long> bookingIds = bookingsPage.getContent().stream()
                .map(Booking::getBookingId)
                .toList();

        Map<Long, Integer> ticketCountsByBookingId = new HashMap<>();
        for (BookingItemRepository.BookingItemQuantityProjection projection :
                bookingItemRepository.sumQuantityByBookingIds(bookingIds)) {
            ticketCountsByBookingId.put(projection.getBookingId(), projection.getTotalQuantity());
        }

        Page<BookingSummaryResponse> mapped = bookingsPage.map(booking ->
                BookingSummaryResponse.fromEntity(
                        booking,
                        ticketCountsByBookingId.getOrDefault(booking.getBookingId(), 0)
                ));
        return PagedResponse.from(mapped);
    }

    public BookingResponse getBookingById(Long bookingId, Long currentUserId, boolean isAdmin) {
        Booking booking = bookingRepository.findWithDetailsByBookingId(bookingId).orElse(null);
        return getAccessibleBooking(booking, currentUserId, isAdmin, "Booking not found with id: " + bookingId);
    }

    public BookingResponse getBookingByReference(String bookingReference, Long currentUserId, boolean isAdmin) {
        String normalizedRef = bookingReference != null ? bookingReference.trim() : "";
        Booking booking = normalizedRef.isEmpty()
                ? null
                : bookingRepository.findWithDetailsByBookingReference(normalizedRef).orElse(null);
        return getAccessibleBooking(
                booking, currentUserId, isAdmin, "Booking not found with reference: " + normalizedRef);
    }

    @Transactional
    public BookingResponse cancelBooking(Long bookingId, Long currentUserId, boolean isAdmin) {
        Booking booking = bookingRepository.findByIdWithLock(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));

        if (!isAdmin && !isOwner(booking, currentUserId)) {
            throw new AccessDeniedException("You do not have permission to cancel this booking");
        }

        if (booking.getStatus() == Booking.BookingStatus.CONFIRMED) {
            throw new InvalidStateTransitionException("Confirmed bookings cannot be cancelled");
        }
        if (booking.getStatus() == Booking.BookingStatus.CANCELLED
                || booking.getStatus() == Booking.BookingStatus.EXPIRED) {
            throw new InvalidStateTransitionException(
                    "Booking cannot be cancelled from terminal status: " + booking.getStatus());
        }

        List<BookingItem> items = bookingExpirationService.releaseHeldInventoryForBooking(booking);

        Instant now = clock.instant();
        boolean isExpired = booking.getExpiresAt() != null && !booking.getExpiresAt().isAfter(now);
        booking.setStatus(isExpired ? Booking.BookingStatus.EXPIRED : Booking.BookingStatus.CANCELLED);

        Booking saved = bookingRepository.saveAndFlush(booking);
        List<BookingItemResponse> itemResponses = items.stream()
                .map(BookingItemResponse::fromEntity)
                .toList();
        return BookingResponse.fromEntity(saved, itemResponses);
    }

    private BookingResponse executeCreateBooking(Long showId,
                                                 List<TicketQuantityRequest> ticketRequests,
                                                 Long currentUserId) {
        User customer = userRepository.findById(currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + currentUserId));
        if (!customer.isEnabled()) {
            throw new DisabledException("User account is disabled");
        }

        Show show = showRepository.findByIdWithLock(showId)
                .orElseThrow(() -> new ResourceNotFoundException("Show not found with id: " + showId));

        Event event = show.getEvent();
        if (event == null || event.getStatus() != Event.EventStatus.PUBLISHED) {
            throw new InvalidStateTransitionException("Bookings can only be created for published events");
        }
        if (show.getStatus() != Show.ShowStatus.SCHEDULED) {
            throw new InvalidStateTransitionException(
                    "Bookings can only be created for scheduled shows; current status is " + show.getStatus());
        }

        Instant now = clock.instant();
        if (!show.getStartsAt().isAfter(now)) {
            throw new InvalidStateTransitionException("Bookings cannot be created for shows that have already started");
        }

        List<ReservedTicket> reservedTickets = inventoryReservationService.reserveTickets(showId, ticketRequests);

        BigDecimal subtotal = reservedTickets.stream()
                .map(ReservedTicket::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal totalAmount = subtotal;

        Booking booking = new Booking(
                generateBookingReference(),
                customer,
                show,
                subtotal,
                totalAmount,
                DEFAULT_CURRENCY,
                now.plus(holdDurationMinutes, ChronoUnit.MINUTES)
        );
        booking.setStatus(Booking.BookingStatus.HELD);

        Booking savedBooking = bookingRepository.saveAndFlush(booking);

        List<BookingItem> itemsToSave = reservedTickets.stream()
                .map(reserved -> new BookingItem(
                        savedBooking,
                        show,
                        ticketTypeRepository.getReferenceById(reserved.ticketTypeId()),
                        reserved.reservedQuantity(),
                        reserved.unitPrice(),
                        reserved.lineTotal()
                ))
                .toList();

        List<BookingItem> savedItems = bookingItemRepository.saveAllAndFlush(itemsToSave);
        List<BookingItemResponse> itemResponses = savedItems.stream()
                .map(BookingItemResponse::fromEntity)
                .toList();

        return BookingResponse.fromEntity(savedBooking, itemResponses);
    }

    private List<TicketQuantityRequest> validateAndExtractTicketRequests(CreateBookingRequest request) {
        if (request == null || request.showId() == null) {
            throw new BadRequestException("Show ID is required");
        }
        if (request.items() == null || request.items().isEmpty()) {
            throw new BadRequestException("At least one ticket item is required");
        }

        Set<Long> seenTicketTypeIds = new HashSet<>();
        int totalQuantity = 0;

        for (BookingItemRequest item : request.items()) {
            if (item == null || item.ticketTypeId() == null) {
                throw new BadRequestException("Ticket type ID is required");
            }
            if (!seenTicketTypeIds.add(item.ticketTypeId())) {
                throw new BadRequestException(
                        "Duplicate ticket type ID in booking request: " + item.ticketTypeId());
            }
            if (item.quantity() == null || item.quantity() < 1) {
                throw new BadRequestException("Quantity must be at least 1");
            }
            try {
                totalQuantity = Math.addExact(totalQuantity, item.quantity());
            } catch (ArithmeticException ex) {
                throw new BadRequestException(
                        "Total tickets per booking cannot exceed " + maxTicketsPerBooking);
            }
        }

        if (totalQuantity > maxTicketsPerBooking) {
            throw new BadRequestException(
                    "Total tickets per booking cannot exceed " + maxTicketsPerBooking);
        }

        return request.items().stream()
                .map(item -> new TicketQuantityRequest(item.ticketTypeId(), item.quantity()))
                .toList();
    }

    private BookingResponse getAccessibleBooking(Booking booking,
                                                 Long currentUserId,
                                                 boolean isAdmin,
                                                 String notFoundMessage) {
        if (booking == null || (!isAdmin && !isOwner(booking, currentUserId))) {
            throw new ResourceNotFoundException(notFoundMessage);
        }

        List<BookingItemResponse> items = bookingItemRepository
                .findByBooking_BookingIdOrderByBookingItemIdAsc(booking.getBookingId())
                .stream()
                .map(BookingItemResponse::fromEntity)
                .toList();

        return BookingResponse.fromEntity(booking, items);
    }

    private boolean isOwner(Booking booking, Long currentUserId) {
        return currentUserId != null
                && booking.getCustomer() != null
                && booking.getCustomer().getUserId().equals(currentUserId);
    }

    private String generateBookingReference() {
        return "BK-" + UUID.randomUUID().toString().replace("-", "").toUpperCase().substring(0, 20);
    }

    private boolean isBookingReferenceConstraintViolation(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            String message = cause.getMessage();
            if (message != null && (message.contains("bookings_booking_reference_key")
                    || message.contains("booking_reference"))) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
