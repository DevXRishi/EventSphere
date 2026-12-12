package com.eventsphere.inventory.service;

import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.inventory.dto.ReservedTicket;
import com.eventsphere.inventory.dto.TicketQuantityRequest;
import com.eventsphere.inventory.dto.TicketTypeResponse;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.entity.ShowTicketType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryReservationServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Mock
    private TicketTypeRepository ticketTypeRepository;

    private InventoryReservationService reservationService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        reservationService = new InventoryReservationService(ticketTypeRepository, fixedClock);
    }

    private Show buildShow(Long showId) {
        Show show = new Show();
        show.setShowId(showId);
        return show;
    }

    private ShowTicketType buildTicketType(Show show,
                                           Long ticketTypeId,
                                           String name,
                                           BigDecimal price,
                                           int total,
                                           int held,
                                           int sold,
                                           boolean active) {
        ShowTicketType type = new ShowTicketType(show, name, "Desc", price, total);
        type.setTicketTypeId(ticketTypeId);
        type.setHeldQuantity(held);
        type.setSoldQuantity(sold);
        type.setActive(active);
        return type;
    }

    @Test
    @DisplayName("Successful reservation increments heldQuantity and calculates totals from DB prices")
    void testReserveTicketsSuccess() {
        Show show = buildShow(50L);
        ShowTicketType vip = buildTicketType(show, 10L, "VIP", new BigDecimal("999.00"), 100, 10, 20, true);
        vip.setSalesStartAt(FIXED_NOW.minusSeconds(3600));
        vip.setSalesEndAt(FIXED_NOW.plusSeconds(3600));

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L)))
                .thenReturn(List.of(vip));

        List<ReservedTicket> reserved = reservationService.reserveTickets(
                50L, List.of(new TicketQuantityRequest(10L, 4)));

        assertEquals(1, reserved.size());
        ReservedTicket item = reserved.get(0);
        assertEquals(10L, item.ticketTypeId());
        assertEquals("VIP", item.ticketName());
        assertEquals(new BigDecimal("999.00"), item.unitPrice());
        assertEquals(4, item.reservedQuantity());
        assertEquals(new BigDecimal("3996.00"), item.lineTotal());
        assertEquals(14, vip.getHeldQuantity());
        assertEquals(66, vip.getAvailableQuantity());
        verify(ticketTypeRepository).saveAll(List.of(vip));
    }

    @Test
    @DisplayName("Insufficient inventory rejects reservation with InvalidStateTransitionException (409)")
    void testReserveInsufficientInventoryRejected() {
        Show show = buildShow(50L);
        ShowTicketType ga = buildTicketType(show, 10L, "GA", new BigDecimal("500.00"), 100, 40, 57, true);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L)))
                .thenReturn(List.of(ga));

        assertThrows(InvalidStateTransitionException.class, () ->
                reservationService.reserveTickets(50L, List.of(new TicketQuantityRequest(10L, 4))));

        assertEquals(40, ga.getHeldQuantity());
        verify(ticketTypeRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Inactive ticket type rejects new reservation")
    void testReserveInactiveTicketTypeRejected() {
        Show show = buildShow(50L);
        ShowTicketType vip = buildTicketType(show, 10L, "VIP", new BigDecimal("999.00"), 100, 0, 0, false);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L)))
                .thenReturn(List.of(vip));

        assertThrows(InvalidStateTransitionException.class, () ->
                reservationService.reserveTickets(50L, List.of(new TicketQuantityRequest(10L, 2))));

        assertEquals(0, vip.getHeldQuantity());
        verify(ticketTypeRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Ticket type belonging to another show is rejected with ResourceNotFoundException (404)")
    void testReserveTicketFromAnotherShowRejected() {
        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(99L)))
                .thenReturn(List.of());

        assertThrows(ResourceNotFoundException.class, () ->
                reservationService.reserveTickets(50L, List.of(new TicketQuantityRequest(99L, 1))));
    }

    @Test
    @DisplayName("Sales window violations (before salesStartAt or after salesEndAt) reject reservation")
    void testReserveSalesWindowViolationsRejected() {
        Show show = buildShow(50L);

        ShowTicketType notStarted = buildTicketType(show, 10L, "Early", new BigDecimal("250.00"), 50, 0, 0, true);
        notStarted.setSalesStartAt(FIXED_NOW.plusSeconds(60));
        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L)))
                .thenReturn(List.of(notStarted));

        assertThrows(InvalidStateTransitionException.class, () ->
                reservationService.reserveTickets(50L, List.of(new TicketQuantityRequest(10L, 1))));

        ShowTicketType ended = buildTicketType(show, 11L, "Flash", new BigDecimal("250.00"), 50, 0, 0, true);
        ended.setSalesEndAt(FIXED_NOW.minusSeconds(1));
        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(11L)))
                .thenReturn(List.of(ended));

        assertThrows(InvalidStateTransitionException.class, () ->
                reservationService.reserveTickets(50L, List.of(new TicketQuantityRequest(11L, 1))));
    }

    @Test
    @DisplayName("Multiple ticket types are sorted and locked in ascending ticketTypeId order and duplicates are merged")
    void testReserveMultipleTicketTypesLocksAscendingOrder() {
        Show show = buildShow(50L);
        ShowTicketType tier5 = buildTicketType(show, 5L, "GA", new BigDecimal("500.00"), 100, 0, 0, true);
        ShowTicketType tier20 = buildTicketType(show, 20L, "VIP", new BigDecimal("1000.00"), 50, 0, 0, true);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(5L, 20L)))
                .thenReturn(List.of(tier5, tier20));

        // Caller submits IDs unsorted (20, 5) and duplicates (5 twice)
        List<ReservedTicket> reserved = reservationService.reserveTickets(50L, List.of(
                new TicketQuantityRequest(20L, 2),
                new TicketQuantityRequest(5L, 1),
                new TicketQuantityRequest(5L, 2)
        ));

        verify(ticketTypeRepository).findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(5L, 20L));
        assertEquals(2, reserved.size());
        assertEquals(3, tier5.getHeldQuantity());
        assertEquals(2, tier20.getHeldQuantity());
    }

    @Test
    @DisplayName("Releasing held tickets decrements heldQuantity and restores availableQuantity")
    void testReleaseHeldTicketsRestoresAvailability() {
        Show show = buildShow(50L);
        ShowTicketType ga = buildTicketType(show, 10L, "GA", new BigDecimal("500.00"), 100, 15, 25, true);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L)))
                .thenReturn(List.of(ga));

        List<TicketTypeResponse> updated = reservationService.releaseHeldTickets(
                50L, List.of(new TicketQuantityRequest(10L, 6)));

        assertEquals(1, updated.size());
        assertEquals(9, ga.getHeldQuantity());
        assertEquals(66, updated.get(0).availableQuantity());
        verify(ticketTypeRepository).saveAll(List.of(ga));
    }

    @Test
    @DisplayName("Releasing more tickets than currently held is rejected without partial mutation")
    void testReleaseMoreThanHeldRejected() {
        Show show = buildShow(50L);
        ShowTicketType tier1 = buildTicketType(show, 10L, "GA", new BigDecimal("500.00"), 100, 5, 0, true);
        ShowTicketType tier2 = buildTicketType(show, 20L, "VIP", new BigDecimal("900.00"), 50, 2, 0, true);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L, 20L)))
                .thenReturn(List.of(tier1, tier2));

        assertThrows(InvalidStateTransitionException.class, () -> reservationService.releaseHeldTickets(
                50L,
                List.of(new TicketQuantityRequest(10L, 3), new TicketQuantityRequest(20L, 4))));

        assertEquals(5, tier1.getHeldQuantity());
        assertEquals(2, tier2.getHeldQuantity());
        verify(ticketTypeRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Confirmation transfers heldQuantity to soldQuantity while keeping availableQuantity intact")
    void testConfirmHeldTicketsTransfersToSold() {
        Show show = buildShow(50L);
        ShowTicketType vip = buildTicketType(show, 10L, "VIP", new BigDecimal("999.00"), 100, 12, 30, true);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L)))
                .thenReturn(List.of(vip));

        List<TicketTypeResponse> result = reservationService.confirmHeldTickets(
                50L, List.of(new TicketQuantityRequest(10L, 5)));

        assertEquals(7, vip.getHeldQuantity());
        assertEquals(35, vip.getSoldQuantity());
        assertEquals(58, result.get(0).availableQuantity());
        verify(ticketTypeRepository).saveAll(List.of(vip));
    }

    @Test
    @DisplayName("Failure on second ticket type in multi-ticket reservation leaves zero partial inventory updates")
    void testMultiTicketReservationFailurePreventsPartialUpdate() {
        Show show = buildShow(50L);
        ShowTicketType tier1 = buildTicketType(show, 10L, "GA", new BigDecimal("500.00"), 100, 10, 10, true);
        ShowTicketType tier2 = buildTicketType(show, 20L, "VIP", new BigDecimal("999.00"), 20, 15, 4, true); // only 1 left

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L, 20L)))
                .thenReturn(List.of(tier1, tier2));

        assertThrows(InvalidStateTransitionException.class, () -> reservationService.reserveTickets(
                50L,
                List.of(new TicketQuantityRequest(10L, 5), new TicketQuantityRequest(20L, 2))));

        // First tier must remain completely unmodified
        assertEquals(10, tier1.getHeldQuantity());
        assertEquals(15, tier2.getHeldQuantity());
        verify(ticketTypeRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Deactivated ticket types can still have existing holds released or confirmed")
    void testDeactivatedTicketTypesAllowReleaseAndConfirm() {
        Show show = buildShow(50L);
        ShowTicketType deactivated = buildTicketType(show, 10L, "Early Bird", new BigDecimal("300.00"), 50, 10, 5, false);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L)))
                .thenReturn(List.of(deactivated));

        List<TicketTypeResponse> confirmed = reservationService.confirmHeldTickets(
                50L, List.of(new TicketQuantityRequest(10L, 4)));
        assertFalse(confirmed.get(0).isActive());
        assertEquals(6, deactivated.getHeldQuantity());
        assertEquals(9, deactivated.getSoldQuantity());

        List<TicketTypeResponse> released = reservationService.releaseHeldTickets(
                50L, List.of(new TicketQuantityRequest(10L, 2)));
        assertFalse(released.get(0).isActive());
        assertEquals(4, deactivated.getHeldQuantity());
        assertEquals(9, deactivated.getSoldQuantity());
    }

    @Test
    @DisplayName("Zero or negative quantities and empty items reject with BadRequestException (400)")
    void testInvalidRequestQuantitiesRejectedWithBadRequest() {
        assertThrows(BadRequestException.class, () ->
                reservationService.reserveTickets(50L, List.of(new TicketQuantityRequest(10L, 0))));
        assertThrows(BadRequestException.class, () ->
                reservationService.reserveTickets(50L, List.of(new TicketQuantityRequest(10L, -2))));
        assertThrows(BadRequestException.class, () ->
                reservationService.reserveTickets(50L, List.of()));
    }
}
