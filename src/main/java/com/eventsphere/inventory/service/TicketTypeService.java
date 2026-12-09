package com.eventsphere.inventory.service;

import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.entity.Event;
import com.eventsphere.inventory.dto.CreateTicketTypeRequest;
import com.eventsphere.inventory.dto.TicketTypeResponse;
import com.eventsphere.inventory.dto.UpdateTicketTypeRequest;
import com.eventsphere.inventory.dto.UpdateTicketTypeStatusRequest;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.entity.ShowTicketType;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.venue.entity.Venue;
import com.eventsphere.venue.repository.VenueRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class TicketTypeService {

    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_PRICE_INTEGER_DIGITS = 10;
    private static final int MAX_PRICE_SCALE = 2;

    private final TicketTypeRepository ticketTypeRepository;
    private final ShowRepository showRepository;
    private final VenueRepository venueRepository;

    public TicketTypeService(TicketTypeRepository ticketTypeRepository,
                             ShowRepository showRepository,
                             VenueRepository venueRepository) {
        this.ticketTypeRepository = ticketTypeRepository;
        this.showRepository = showRepository;
        this.venueRepository = venueRepository;
    }

    @Transactional
    public TicketTypeResponse createTicketType(Long showId,
                                               CreateTicketTypeRequest request,
                                               Long currentUserId,
                                               boolean isAdmin) {
        Venue venue = lockVenueForShowOrThrow(showId);
        Show show = lockShowOrThrow(showId);
        verifyOwnership(show.getEvent(), currentUserId, isAdmin,
                "You do not have permission to create ticket types for this show");
        verifyShowAndEventModifiable(show);

        String normalizedName = normalizeAndValidateName(request.ticketName());
        if (ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCase(showId, normalizedName)) {
            throw new DuplicateResourceException(
                    "Ticket type with name '" + normalizedName + "' already exists for show: " + showId);
        }

        BigDecimal normalizedPrice = normalizeAndValidatePrice(request.price());
        int totalQuantity = validateTotalQuantity(request.totalQuantity());
        validateSalesWindow(request.salesStartAt(), request.salesEndAt(), show.getStartsAt());

        long currentAllocated = ticketTypeRepository.sumTotalQuantityByShowId(showId);
        validateVenueCapacity(venue, currentAllocated, totalQuantity);

        ShowTicketType ticketType = new ShowTicketType(
                show,
                normalizedName,
                normalizeOptionalText(request.description()),
                normalizedPrice,
                totalQuantity
        );
        ticketType.setSalesStartAt(request.salesStartAt());
        ticketType.setSalesEndAt(request.salesEndAt());
        ticketType.setActive(true);

        ShowTicketType saved = ticketTypeRepository.saveAndFlush(ticketType);
        return TicketTypeResponse.fromEntity(saved);
    }

    public List<TicketTypeResponse> getTicketTypesForShow(Long showId, Long currentUserId, boolean isAdmin) {
        Show show = showRepository.findWithDetailsByShowId(showId).orElse(null);
        boolean canManage = resolveShowReadAccess(show, showId, currentUserId, isAdmin);

        List<ShowTicketType> ticketTypes = canManage
                ? ticketTypeRepository.findByShow_ShowIdOrderByPriceAscTicketTypeIdAsc(showId)
                : ticketTypeRepository.findByShow_ShowIdAndActiveTrueOrderByPriceAscTicketTypeIdAsc(showId);

        return ticketTypes.stream()
                .map(TicketTypeResponse::fromEntity)
                .toList();
    }

    public TicketTypeResponse getTicketTypeById(Long showId,
                                                Long ticketTypeId,
                                                Long currentUserId,
                                                boolean isAdmin) {
        Show show = showRepository.findWithDetailsByShowId(showId).orElse(null);
        boolean canManage = resolveShowReadAccess(show, showId, currentUserId, isAdmin);

        ShowTicketType ticketType = (canManage
                ? ticketTypeRepository.findByTicketTypeIdAndShow_ShowId(ticketTypeId, showId)
                : ticketTypeRepository.findByTicketTypeIdAndShow_ShowIdAndActiveTrue(ticketTypeId, showId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Ticket type not found with id: " + ticketTypeId + " for show: " + showId));

        return TicketTypeResponse.fromEntity(ticketType);
    }

    @Transactional
    public TicketTypeResponse updateTicketType(Long showId,
                                               Long ticketTypeId,
                                               UpdateTicketTypeRequest request,
                                               Long currentUserId,
                                               boolean isAdmin) {
        Venue venue = lockVenueForShowOrThrow(showId);
        Show show = lockShowOrThrow(showId);
        verifyOwnership(show.getEvent(), currentUserId, isAdmin,
                "You do not have permission to update ticket types for this show");
        verifyShowAndEventModifiable(show);

        ShowTicketType ticketType = lockTicketTypeOrThrow(showId, ticketTypeId);

        String normalizedName = normalizeAndValidateName(request.ticketName());
        if (ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCaseAndTicketTypeIdNot(
                showId, normalizedName, ticketTypeId)) {
            throw new DuplicateResourceException(
                    "Ticket type with name '" + normalizedName + "' already exists for show: " + showId);
        }

        BigDecimal normalizedPrice = normalizeAndValidatePrice(request.price());
        int totalQuantity = validateTotalQuantity(request.totalQuantity());
        validateSalesWindow(request.salesStartAt(), request.salesEndAt(), show.getStartsAt());

        int committedQuantity = ticketType.getHeldQuantity() + ticketType.getSoldQuantity();
        if (totalQuantity < committedQuantity) {
            throw new InvalidStateTransitionException(
                    "Total quantity (" + totalQuantity + ") cannot be less than held + sold quantity (" + committedQuantity + ")");
        }

        long otherAllocated = ticketTypeRepository.sumTotalQuantityByShowIdExcluding(showId, ticketTypeId);
        validateVenueCapacity(venue, otherAllocated, totalQuantity);

        ticketType.setTicketName(normalizedName);
        ticketType.setDescription(normalizeOptionalText(request.description()));
        ticketType.setPrice(normalizedPrice);
        ticketType.setTotalQuantity(totalQuantity);
        ticketType.setSalesStartAt(request.salesStartAt());
        ticketType.setSalesEndAt(request.salesEndAt());

        ShowTicketType saved = ticketTypeRepository.saveAndFlush(ticketType);
        return TicketTypeResponse.fromEntity(saved);
    }

    @Transactional
    public TicketTypeResponse updateTicketTypeStatus(Long showId,
                                                     Long ticketTypeId,
                                                     UpdateTicketTypeStatusRequest request,
                                                     Long currentUserId,
                                                     boolean isAdmin) {
        Show show = lockShowOrThrow(showId);
        verifyOwnership(show.getEvent(), currentUserId, isAdmin,
                "You do not have permission to update ticket type status for this show");
        verifyShowAndEventModifiable(show);

        ShowTicketType ticketType = lockTicketTypeOrThrow(showId, ticketTypeId);
        ticketType.setActive(Boolean.TRUE.equals(request.active()));

        ShowTicketType saved = ticketTypeRepository.saveAndFlush(ticketType);
        return TicketTypeResponse.fromEntity(saved);
    }

    @Transactional
    public List<ShowTicketType> lockTicketTypesForShowInOrder(Long showId, Collection<Long> ticketTypeIds) {
        if (ticketTypeIds == null || ticketTypeIds.isEmpty()) {
            return List.of();
        }
        List<Long> sortedUniqueIds = ticketTypeIds.stream()
                .distinct()
                .sorted()
                .toList();

        List<ShowTicketType> locked = ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(showId, sortedUniqueIds);
        if (locked.size() != sortedUniqueIds.size()) {
            Set<Long> foundIds = locked.stream()
                    .map(ShowTicketType::getTicketTypeId)
                    .collect(Collectors.toSet());
            Long missingId = sortedUniqueIds.stream()
                    .filter(id -> !foundIds.contains(id))
                    .findFirst()
                    .orElse(sortedUniqueIds.get(0));
            throw new ResourceNotFoundException(
                    "Ticket type not found with id: " + missingId + " for show: " + showId);
        }
        return locked;
    }

    private Venue lockVenueForShowOrThrow(Long showId) {
        Long venueId = showRepository.findVenueIdByShowId(showId)
                .orElseThrow(() -> new ResourceNotFoundException("Show not found with id: " + showId));
        return venueRepository.findByIdWithLock(venueId)
                .orElseThrow(() -> new ResourceNotFoundException("Venue not found with id: " + venueId));
    }

    private Show lockShowOrThrow(Long showId) {
        return showRepository.findByIdWithLock(showId)
                .orElseThrow(() -> new ResourceNotFoundException("Show not found with id: " + showId));
    }

    private ShowTicketType lockTicketTypeOrThrow(Long showId, Long ticketTypeId) {
        return ticketTypeRepository.findByIdAndShowIdWithLock(ticketTypeId, showId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Ticket type not found with id: " + ticketTypeId + " for show: " + showId));
    }

    private boolean resolveShowReadAccess(Show show, Long showId, Long currentUserId, boolean isAdmin) {
        if (show == null) {
            if (currentUserId == null) {
                throw new AuthenticationCredentialsNotFoundException("Authentication is required to access this resource");
            }
            throw new ResourceNotFoundException("Show not found with id: " + showId);
        }

        Event event = show.getEvent();
        if (currentUserId != null && (isAdmin || isEventOwner(event, currentUserId))) {
            return true;
        }

        if (event != null
                && event.getStatus() == Event.EventStatus.PUBLISHED
                && show.getStatus() == Show.ShowStatus.SCHEDULED) {
            return false;
        }

        if (currentUserId == null) {
            throw new AuthenticationCredentialsNotFoundException("Authentication is required to access this resource");
        }
        throw new ResourceNotFoundException("Show not found with id: " + showId);
    }

    private void verifyShowAndEventModifiable(Show show) {
        if (show.getStatus() == Show.ShowStatus.CANCELLED || show.getStatus() == Show.ShowStatus.COMPLETED) {
            throw new InvalidStateTransitionException(
                    "Cannot manage ticket types for show in status: " + show.getStatus());
        }
        Event event = show.getEvent();
        if (event != null
                && (event.getStatus() == Event.EventStatus.CANCELLED || event.getStatus() == Event.EventStatus.COMPLETED)) {
            throw new InvalidStateTransitionException(
                    "Cannot manage ticket types for event in status: " + event.getStatus());
        }
    }

    private String normalizeAndValidateName(String ticketName) {
        if (ticketName == null || ticketName.trim().isEmpty()) {
            throw new BadRequestException("Ticket name is required");
        }
        String trimmed = ticketName.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new BadRequestException("Ticket name must not exceed " + MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }

    private BigDecimal normalizeAndValidatePrice(BigDecimal price) {
        if (price == null) {
            throw new BadRequestException("Price is required");
        }
        if (price.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("Price cannot be negative");
        }
        BigDecimal stripped = price.stripTrailingZeros();
        int effectiveScale = Math.max(0, stripped.scale());
        if (effectiveScale > MAX_PRICE_SCALE) {
            throw new BadRequestException("Price must have at most 2 fractional digits");
        }
        int integerDigits = Math.max(1, stripped.precision() - stripped.scale());
        if (integerDigits > MAX_PRICE_INTEGER_DIGITS) {
            throw new BadRequestException("Price must have at most 10 integer digits");
        }
        return price.setScale(MAX_PRICE_SCALE, RoundingMode.UNNECESSARY);
    }

    private int validateTotalQuantity(Integer totalQuantity) {
        if (totalQuantity == null || totalQuantity < 0) {
            throw new BadRequestException("Total quantity cannot be negative");
        }
        return totalQuantity;
    }

    private void validateSalesWindow(Instant salesStartAt, Instant salesEndAt, Instant showStartsAt) {
        if (salesStartAt != null && salesEndAt != null && !salesEndAt.isAfter(salesStartAt)) {
            throw new BadRequestException("Sales end time must be strictly after sales start time");
        }
        if (salesEndAt != null && showStartsAt != null && salesEndAt.isAfter(showStartsAt)) {
            throw new BadRequestException("Sales end time cannot be later than the show start time");
        }
        if (salesStartAt != null && showStartsAt != null && salesStartAt.isAfter(showStartsAt)) {
            throw new BadRequestException("Sales start time cannot be later than the show start time");
        }
    }

    private void validateVenueCapacity(Venue venue, long existingAllocated, int requestedQuantity) {
        if (venue == null || venue.getCapacity() == null) {
            throw new BadRequestException("Show venue capacity is not configured");
        }
        long venueCapacity = venue.getCapacity();
        long updatedTotal = existingAllocated + requestedQuantity;
        if (updatedTotal > venueCapacity) {
            throw new InvalidStateTransitionException(
                    "Total allocated ticket quantity (" + updatedTotal + ") exceeds venue capacity (" + venueCapacity + ")");
        }
    }

    private String normalizeOptionalText(String text) {
        return text != null ? text.trim() : null;
    }

    private boolean isEventOwner(Event event, Long currentUserId) {
        return currentUserId != null
                && event != null
                && event.getOrganizer() != null
                && event.getOrganizer().getUserId().equals(currentUserId);
    }

    private void verifyOwnership(Event event, Long currentUserId, boolean isAdmin, String deniedMessage) {
        if (!isEventOwner(event, currentUserId) && !isAdmin) {
            throw new AccessDeniedException(deniedMessage);
        }
    }
}
