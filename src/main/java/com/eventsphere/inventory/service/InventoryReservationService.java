package com.eventsphere.inventory.service;

import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.inventory.dto.ReservedTicket;
import com.eventsphere.inventory.dto.TicketQuantityRequest;
import com.eventsphere.inventory.dto.TicketTypeResponse;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.show.entity.ShowTicketType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class InventoryReservationService {

    private final TicketTypeRepository ticketTypeRepository;
    private final Clock clock;

    public InventoryReservationService(TicketTypeRepository ticketTypeRepository, Clock clock) {
        this.ticketTypeRepository = ticketTypeRepository;
        this.clock = clock;
    }

    @Transactional
    public List<ReservedTicket> reserveTickets(Long showId, Collection<TicketQuantityRequest> requests) {
        NavigableMap<Long, Integer> requestedQuantities = normalizeAndAggregateRequests(showId, requests);
        List<Long> sortedIds = new ArrayList<>(requestedQuantities.keySet());
        List<ShowTicketType> lockedTicketTypes = lockTicketTypesForShow(showId, sortedIds);

        Instant now = clock.instant();

        // Pass 1: validate every locked ticket type before modifying any counter.
        for (ShowTicketType ticketType : lockedTicketTypes) {
            int requestedQty = requestedQuantities.get(ticketType.getTicketTypeId());
            verifyBelongsToShow(ticketType, showId);

            if (!ticketType.isActive()) {
                throw new InvalidStateTransitionException(
                        "Ticket type '" + ticketType.getTicketName() + "' is inactive and cannot be reserved");
            }

            validateSalesWindow(ticketType, now);

            int available = ticketType.getAvailableQuantity();
            if (available < requestedQty) {
                throw new InvalidStateTransitionException(
                        "Insufficient available tickets for '" + ticketType.getTicketName()
                                + "': requested " + requestedQty + ", available " + available);
            }
        }

        // Pass 2: mutate held quantities and compute line totals from database prices.
        List<ReservedTicket> reserved = new ArrayList<>(lockedTicketTypes.size());
        for (ShowTicketType ticketType : lockedTicketTypes) {
            int requestedQty = requestedQuantities.get(ticketType.getTicketTypeId());
            int currentHeld = nonNullCounter(ticketType.getHeldQuantity());
            ticketType.setHeldQuantity(Math.addExact(currentHeld, requestedQty));

            BigDecimal unitPrice = ticketType.getPrice();
            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(requestedQty));
            reserved.add(new ReservedTicket(
                    ticketType.getTicketTypeId(),
                    ticketType.getTicketName(),
                    unitPrice,
                    requestedQty,
                    lineTotal
            ));
        }

        ticketTypeRepository.saveAll(lockedTicketTypes);
        return reserved;
    }

    @Transactional
    public List<TicketTypeResponse> releaseHeldTickets(Long showId, Collection<TicketQuantityRequest> requests) {
        NavigableMap<Long, Integer> releaseQuantities = normalizeAndAggregateRequests(showId, requests);
        List<Long> sortedIds = new ArrayList<>(releaseQuantities.keySet());
        List<ShowTicketType> lockedTicketTypes = lockTicketTypesForShow(showId, sortedIds);

        // Inactive ticket types remain releasable when an existing hold expires or is cancelled.
        for (ShowTicketType ticketType : lockedTicketTypes) {
            int releaseQty = releaseQuantities.get(ticketType.getTicketTypeId());
            verifyBelongsToShow(ticketType, showId);

            int currentHeld = nonNullCounter(ticketType.getHeldQuantity());
            if (releaseQty > currentHeld) {
                throw new InvalidStateTransitionException(
                        "Cannot release " + releaseQty + " held tickets for '" + ticketType.getTicketName()
                                + "'; only " + currentHeld + " currently held");
            }
        }

        for (ShowTicketType ticketType : lockedTicketTypes) {
            int releaseQty = releaseQuantities.get(ticketType.getTicketTypeId());
            ticketType.setHeldQuantity(nonNullCounter(ticketType.getHeldQuantity()) - releaseQty);
        }

        ticketTypeRepository.saveAll(lockedTicketTypes);
        return lockedTicketTypes.stream()
                .map(TicketTypeResponse::fromEntity)
                .toList();
    }

    @Transactional
    public List<TicketTypeResponse> confirmHeldTickets(Long showId, Collection<TicketQuantityRequest> requests) {
        NavigableMap<Long, Integer> confirmQuantities = normalizeAndAggregateRequests(showId, requests);
        List<Long> sortedIds = new ArrayList<>(confirmQuantities.keySet());
        List<ShowTicketType> lockedTicketTypes = lockTicketTypesForShow(showId, sortedIds);

        // Inactive ticket types remain confirmable for already-held reservations.
        for (ShowTicketType ticketType : lockedTicketTypes) {
            int confirmQty = confirmQuantities.get(ticketType.getTicketTypeId());
            verifyBelongsToShow(ticketType, showId);

            int currentHeld = nonNullCounter(ticketType.getHeldQuantity());
            if (confirmQty > currentHeld) {
                throw new InvalidStateTransitionException(
                        "Cannot confirm " + confirmQty + " held tickets for '" + ticketType.getTicketName()
                                + "'; only " + currentHeld + " currently held");
            }

            int newHeld = currentHeld - confirmQty;
            int newSold = Math.addExact(nonNullCounter(ticketType.getSoldQuantity()), confirmQty);
            int totalQty = nonNullCounter(ticketType.getTotalQuantity());
            if (newHeld + newSold > totalQty) {
                throw new InvalidStateTransitionException(
                        "Confirming " + confirmQty + " tickets for '" + ticketType.getTicketName()
                                + "' would exceed total quantity (" + totalQty + ")");
            }
        }

        for (ShowTicketType ticketType : lockedTicketTypes) {
            int confirmQty = confirmQuantities.get(ticketType.getTicketTypeId());
            ticketType.setHeldQuantity(nonNullCounter(ticketType.getHeldQuantity()) - confirmQty);
            ticketType.setSoldQuantity(nonNullCounter(ticketType.getSoldQuantity()) + confirmQty);
        }

        ticketTypeRepository.saveAll(lockedTicketTypes);
        return lockedTicketTypes.stream()
                .map(TicketTypeResponse::fromEntity)
                .toList();
    }

    private NavigableMap<Long, Integer> normalizeAndAggregateRequests(Long showId, Collection<TicketQuantityRequest> requests) {
        if (showId == null) {
            throw new BadRequestException("Show ID is required");
        }
        if (requests == null || requests.isEmpty()) {
            throw new BadRequestException("At least one ticket type item is required");
        }

        NavigableMap<Long, Integer> aggregated = new TreeMap<>();
        for (TicketQuantityRequest item : requests) {
            if (item == null || item.ticketTypeId() == null) {
                throw new BadRequestException("Ticket type ID is required");
            }
            if (item.quantity() == null || item.quantity() <= 0) {
                throw new BadRequestException("Ticket quantity must be positive");
            }
            try {
                aggregated.merge(item.ticketTypeId(), item.quantity(), Math::addExact);
            } catch (ArithmeticException ex) {
                throw new BadRequestException("Requested ticket quantity exceeds supported maximum");
            }
        }
        return aggregated;
    }

    private List<ShowTicketType> lockTicketTypesForShow(Long showId, List<Long> sortedIds) {
        List<ShowTicketType> locked = ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(showId, sortedIds);
        if (locked.size() != sortedIds.size()) {
            Set<Long> foundIds = locked.stream()
                    .map(ShowTicketType::getTicketTypeId)
                    .collect(Collectors.toSet());
            Long missingId = sortedIds.stream()
                    .filter(id -> !foundIds.contains(id))
                    .findFirst()
                    .orElse(sortedIds.get(0));
            throw new ResourceNotFoundException(
                    "Ticket type not found with id: " + missingId + " for show: " + showId);
        }
        return locked;
    }

    private void verifyBelongsToShow(ShowTicketType ticketType, Long expectedShowId) {
        if (ticketType.getShow() != null
                && ticketType.getShow().getShowId() != null
                && !expectedShowId.equals(ticketType.getShow().getShowId())) {
            throw new ResourceNotFoundException(
                    "Ticket type not found with id: " + ticketType.getTicketTypeId() + " for show: " + expectedShowId);
        }
    }

    private void validateSalesWindow(ShowTicketType ticketType, Instant now) {
        Instant salesStartAt = ticketType.getSalesStartAt();
        Instant salesEndAt = ticketType.getSalesEndAt();

        if (salesStartAt != null && now.isBefore(salesStartAt)) {
            throw new InvalidStateTransitionException(
                    "Sales have not started for ticket type '" + ticketType.getTicketName() + "'");
        }
        if (salesEndAt != null && now.isAfter(salesEndAt)) {
            throw new InvalidStateTransitionException(
                    "Sales have ended for ticket type '" + ticketType.getTicketName() + "'");
        }
    }

    private int nonNullCounter(Integer value) {
        return value != null ? value : 0;
    }
}
