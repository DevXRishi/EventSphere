package com.eventsphere.event.service;

import com.eventsphere.booking.service.BookingExpirationService;
import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.common.util.SlugUtils;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class EventService {

    private static final int MAX_SLUG_ATTEMPTS = 5;

    private final EventRepository eventRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final ShowRepository showRepository;
    private final BookingExpirationService bookingExpirationService;
    private final TransactionTemplate requiresNewTxTemplate;

    public EventService(EventRepository eventRepository,
                        CategoryRepository categoryRepository,
                        UserRepository userRepository,
                        ShowRepository showRepository,
                        BookingExpirationService bookingExpirationService,
                        PlatformTransactionManager transactionManager) {
        this.eventRepository = eventRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.showRepository = showRepository;
        this.bookingExpirationService = bookingExpirationService;
        this.requiresNewTxTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public EventResponse createEvent(CreateEventRequest request, Long currentUserId) {
        for (int attempt = 0; attempt < MAX_SLUG_ATTEMPTS; attempt++) {
            final int currentAttempt = attempt;
            try {
                return requiresNewTxTemplate.execute(status -> {
                    User organizer = userRepository.findById(currentUserId)
                            .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + currentUserId));

                    Category category = findActiveCategory(request.categoryId());
                    String slug = (currentAttempt == 0)
                            ? generateUniqueSlug(request.title(), null)
                            : appendRandomSuffix(SlugUtils.toSlug(request.title()));

                    Event event = new Event(
                            organizer,
                            category,
                            request.title().trim(),
                            slug,
                            request.description() != null ? request.description().trim() : null,
                            request.bannerImageUrl() != null ? request.bannerImageUrl().trim() : null
                    );

                    Event saved = eventRepository.saveAndFlush(event);
                    return EventResponse.fromEntity(saved);
                });
            } catch (DataIntegrityViolationException ex) {
                if (attempt == MAX_SLUG_ATTEMPTS - 1 || !isSlugConstraintViolation(ex)) {
                    throw new DuplicateResourceException("Unable to generate a unique slug for the event");
                }
            }
        }
        throw new DuplicateResourceException("Unable to generate a unique slug for the event");
    }

    public List<EventResponse> getMyEvents(Long currentUserId) {
        return eventRepository.findByOrganizer_UserId(currentUserId)
                .stream()
                .map(EventResponse::fromEntity)
                .toList();
    }

    public EventResponse getEventById(Long eventId, Long currentUserId, boolean isAdmin) {
        Event event = eventRepository.findWithDetailsByEventId(eventId).orElse(null);
        return getAccessibleEvent(event, currentUserId, isAdmin, "Event not found with id: " + eventId);
    }

    public EventResponse getEventBySlug(String slug, Long currentUserId, boolean isAdmin) {
        String normalizedSlug = slug != null ? slug.trim() : "";
        Event event = normalizedSlug.isEmpty() ? null : eventRepository.findWithDetailsBySlug(normalizedSlug).orElse(null);
        return getAccessibleEvent(event, currentUserId, isAdmin, "Event not found with slug: " + normalizedSlug);
    }

    private EventResponse getAccessibleEvent(Event event, Long currentUserId, boolean isAdmin, String notFoundMessage) {
        if (event == null) {
            if (currentUserId == null) {
                throw new AuthenticationCredentialsNotFoundException("Authentication is required to access this resource");
            }
            throw new ResourceNotFoundException(notFoundMessage);
        }

        if (event.getStatus() == Event.EventStatus.PUBLISHED) {
            return EventResponse.fromEntity(event);
        }

        if (currentUserId == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication is required to access this resource");
        }

        if (!isOwner(event, currentUserId) && !isAdmin) {
            throw new ResourceNotFoundException(notFoundMessage);
        }

        return EventResponse.fromEntity(event);
    }

    public Event getEventEntity(Long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public EventResponse updateEvent(Long eventId, UpdateEventRequest request, Long currentUserId, boolean isAdmin) {
        for (int attempt = 0; attempt < MAX_SLUG_ATTEMPTS; attempt++) {
            final int currentAttempt = attempt;
            try {
                return requiresNewTxTemplate.execute(status -> {
                    Event event = getEventEntity(eventId);
                    verifyOwnership(event, currentUserId, isAdmin, "You do not have permission to update this event");

                    if (event.getStatus() != Event.EventStatus.DRAFT) {
                        throw new InvalidStateTransitionException("Only draft events can be modified");
                    }

                    Category category = findActiveCategory(request.categoryId());

                    String newTitle = request.title().trim();
                    String oldBaseSlug = SlugUtils.toSlug(event.getTitle());
                    String newBaseSlug = SlugUtils.toSlug(newTitle);

                    if (!event.getTitle().equals(newTitle)) {
                        event.setTitle(newTitle);
                    }

                    if (!oldBaseSlug.equals(newBaseSlug)) {
                        String updatedSlug = (currentAttempt == 0)
                                ? generateUniqueSlug(newTitle, eventId)
                                : appendRandomSuffix(newBaseSlug);
                        event.setSlug(updatedSlug);
                    }

                    event.setCategory(category);
                    event.setDescription(request.description() != null ? request.description().trim() : null);
                    event.setBannerImageUrl(request.bannerImageUrl() != null ? request.bannerImageUrl().trim() : null);

                    Event saved = eventRepository.saveAndFlush(event);
                    return EventResponse.fromEntity(saved);
                });
            } catch (DataIntegrityViolationException ex) {
                if (attempt == MAX_SLUG_ATTEMPTS - 1 || !isSlugConstraintViolation(ex)) {
                    throw new DuplicateResourceException("Unable to generate a unique slug for the event");
                }
            }
        }
        throw new DuplicateResourceException("Unable to generate a unique slug for the event");
    }

    @Transactional
    public EventResponse publishEvent(Long eventId, Long currentUserId, boolean isAdmin) {
        Event event = getEventEntity(eventId);
        verifyOwnership(event, currentUserId, isAdmin, "You do not have permission to publish this event");

        if (event.getStatus() != Event.EventStatus.DRAFT) {
            throw new InvalidStateTransitionException("Event can only be published from DRAFT status");
        }

        List<Show> scheduledShows = showRepository.findByEvent_EventIdAndStatus(eventId, Show.ShowStatus.SCHEDULED);
        if (scheduledShows.isEmpty()) {
            throw new InvalidStateTransitionException("Cannot publish an event without at least one scheduled show");
        }

        event.setStatus(Event.EventStatus.PUBLISHED);
        event.setPublishedAt(Instant.now());

        Event saved = eventRepository.save(event);
        return EventResponse.fromEntity(saved);
    }

    @Transactional
    public EventResponse cancelEvent(Long eventId, Long currentUserId, boolean isAdmin) {
        Event event = eventRepository.findByIdWithLock(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));
        verifyOwnership(event, currentUserId, isAdmin, "You do not have permission to cancel this event");

        if (event.getStatus() == Event.EventStatus.CANCELLED || event.getStatus() == Event.EventStatus.COMPLETED) {
            throw new InvalidStateTransitionException("Cannot cancel event in status: " + event.getStatus());
        }

        List<Long> showIds = showRepository.findByEventIdOrderByShowIdAscWithLock(eventId).stream()
                .map(Show::getShowId)
                .toList();
        bookingExpirationService.releaseHoldsOrRejectConfirmedForShows(
                showIds,
                "Cannot cancel event because confirmed bookings exist"
        );

        event.setStatus(Event.EventStatus.CANCELLED);
        Event saved = eventRepository.save(event);
        return EventResponse.fromEntity(saved);
    }

    private Category findActiveCategory(Long categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + categoryId));
        if (!category.isActive()) {
            throw new BadRequestException("Cannot use inactive category: " + category.getCategoryName());
        }
        return category;
    }

    private boolean isOwner(Event event, Long currentUserId) {
        return currentUserId != null
                && event.getOrganizer() != null
                && event.getOrganizer().getUserId().equals(currentUserId);
    }

    private void verifyOwnership(Event event, Long currentUserId, boolean isAdmin, String deniedMessage) {
        if (!isOwner(event, currentUserId) && !isAdmin) {
            throw new AccessDeniedException(deniedMessage);
        }
    }

    private String generateUniqueSlug(String title, Long excludeEventId) {
        String baseSlug = SlugUtils.toSlug(title);
        String slug = baseSlug;
        int counter = 1;
        while (slugExists(slug, excludeEventId)) {
            slug = baseSlug + "-" + counter++;
        }
        return slug;
    }

    private boolean slugExists(String slug, Long excludeEventId) {
        return excludeEventId == null
                ? eventRepository.existsBySlug(slug)
                : eventRepository.existsBySlugAndEventIdNot(slug, excludeEventId);
    }

    private String appendRandomSuffix(String baseSlug) {
        return baseSlug + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private boolean isSlugConstraintViolation(DataIntegrityViolationException ex) {
        Throwable cause = ex;
        while (cause != null) {
            String message = cause.getMessage();
            if (message != null && (message.contains("events_slug_key") || message.contains("slug"))) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
