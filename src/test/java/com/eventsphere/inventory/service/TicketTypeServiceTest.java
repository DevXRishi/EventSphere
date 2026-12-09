package com.eventsphere.inventory.service;

import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.InvalidStateTransitionException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.inventory.dto.CreateTicketTypeRequest;
import com.eventsphere.inventory.dto.TicketTypeResponse;
import com.eventsphere.inventory.dto.UpdateTicketTypeRequest;
import com.eventsphere.inventory.dto.UpdateTicketTypeStatusRequest;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.entity.ShowTicketType;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.User;
import com.eventsphere.venue.entity.Venue;
import com.eventsphere.venue.repository.VenueRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TicketTypeServiceTest {

    @Mock
    private TicketTypeRepository ticketTypeRepository;

    @Mock
    private ShowRepository showRepository;

    @Mock
    private VenueRepository venueRepository;

    @InjectMocks
    private TicketTypeService ticketTypeService;

    private void stubLocks(Show show) {
        when(showRepository.findVenueIdByShowId(show.getShowId())).thenReturn(Optional.of(show.getVenue().getVenueId()));
        when(venueRepository.findByIdWithLock(show.getVenue().getVenueId())).thenReturn(Optional.of(show.getVenue()));
        when(showRepository.findByIdWithLock(show.getShowId())).thenReturn(Optional.of(show));
    }

    private Show buildShow(Long showId, Long organizerId, int venueCapacity, Show.ShowStatus showStatus, Event.EventStatus eventStatus) {
        User organizer = new User("Org Name", "org@example.com", "hash", "12345");
        organizer.setUserId(organizerId);

        Category category = new Category("Tech", "Tech conferences");
        category.setCategoryId(1L);

        Event event = new Event(organizer, category, "Tech Conf", "tech-conf", "Desc", null);
        event.setEventId(100L);
        event.setStatus(eventStatus);

        Venue venue = new Venue("Main Hall", "123 Road", "Nagpur", "MH", "India", "440001", venueCapacity, organizer);
        venue.setVenueId(200L);

        Instant startsAt = Instant.now().plusSeconds(86400);
        Show show = new Show(event, venue, startsAt, startsAt.plusSeconds(7200));
        show.setShowId(showId);
        show.setStatus(showStatus);
        return show;
    }

    @Test
    @DisplayName("Create ticket type succeeds for owner, locks parent Show, normalizes price, and computes availableQuantity")
    void testCreateTicketTypeSuccess() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.DRAFT);
        Instant salesStart = show.getStartsAt().minusSeconds(3600);
        Instant salesEnd = show.getStartsAt().minusSeconds(600);

        stubLocks(show);
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCase(50L, "VIP Pass")).thenReturn(false);
        when(ticketTypeRepository.sumTotalQuantityByShowId(50L)).thenReturn(200L);
        when(ticketTypeRepository.saveAndFlush(any(ShowTicketType.class))).thenAnswer(inv -> {
            ShowTicketType saved = inv.getArgument(0);
            saved.setTicketTypeId(900L);
            return saved;
        });

        CreateTicketTypeRequest req = new CreateTicketTypeRequest(
                "  VIP Pass ", " Front row ", new BigDecimal("499.5"), 150, salesStart, salesEnd);

        TicketTypeResponse resp = ticketTypeService.createTicketType(50L, req, 10L, false);

        assertNotNull(resp);
        assertEquals(900L, resp.ticketTypeId());
        assertEquals(50L, resp.showId());
        assertEquals("VIP Pass", resp.ticketName());
        assertEquals("Front row", resp.description());
        assertEquals(new BigDecimal("499.50"), resp.price());
        assertEquals(150, resp.totalQuantity());
        assertEquals(0, resp.heldQuantity());
        assertEquals(0, resp.soldQuantity());
        assertEquals(150, resp.availableQuantity());
        assertTrue(resp.isActive());

        InOrder order = inOrder(venueRepository, showRepository, ticketTypeRepository);
        order.verify(venueRepository).findByIdWithLock(200L);
        order.verify(showRepository).findByIdWithLock(50L);
        order.verify(ticketTypeRepository).sumTotalQuantityByShowId(50L);
        order.verify(ticketTypeRepository).saveAndFlush(any(ShowTicketType.class));
    }

    @Test
    @DisplayName("Create ticket type rejects duplicate case-insensitive ticket names within the same show")
    void testCreateDuplicateCaseInsensitiveNameRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        stubLocks(show);
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCase(50L, "vip")).thenReturn(true);

        CreateTicketTypeRequest req = new CreateTicketTypeRequest("  vip ", null, new BigDecimal("100.00"), 50, null, null);

        assertThrows(DuplicateResourceException.class, () ->
                ticketTypeService.createTicketType(50L, req, 10L, false));
    }

    @Test
    @DisplayName("Create ticket type rejects negative or >2 fractional digit prices")
    void testCreateInvalidPriceRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.DRAFT);
        stubLocks(show);
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCase(eq(50L), any())).thenReturn(false);

        CreateTicketTypeRequest negPrice = new CreateTicketTypeRequest("Standard", null, new BigDecimal("-1.00"), 10, null, null);
        assertThrows(BadRequestException.class, () -> ticketTypeService.createTicketType(50L, negPrice, 10L, false));

        CreateTicketTypeRequest tooManyDecimals = new CreateTicketTypeRequest("Standard", null, new BigDecimal("10.123"), 10, null, null);
        assertThrows(BadRequestException.class, () -> ticketTypeService.createTicketType(50L, tooManyDecimals, 10L, false));
    }

    @Test
    @DisplayName("Create ticket type rejects negative total quantity")
    void testCreateInvalidQuantityRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.DRAFT);
        stubLocks(show);
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCase(50L, "Standard")).thenReturn(false);

        CreateTicketTypeRequest req = new CreateTicketTypeRequest("Standard", null, new BigDecimal("50.00"), -5, null, null);

        assertThrows(BadRequestException.class, () -> ticketTypeService.createTicketType(50L, req, 10L, false));
    }

    @Test
    @DisplayName("Create ticket type rejects allocation exceeding venue capacity (including inactive tiers)")
    void testCreateExceedingVenueCapacityRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        stubLocks(show);
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCase(50L, "Balcony")).thenReturn(false);
        when(ticketTypeRepository.sumTotalQuantityByShowId(50L)).thenReturn(600L);

        CreateTicketTypeRequest req = new CreateTicketTypeRequest("Balcony", null, new BigDecimal("250.00"), 200, null, null);

        InvalidStateTransitionException ex = assertThrows(InvalidStateTransitionException.class, () ->
                ticketTypeService.createTicketType(50L, req, 10L, false));
        assertTrue(ex.getMessage().contains("750"));
    }

    @Test
    @DisplayName("Update ticket type rejects increasing quantity beyond venue capacity")
    void testUpdateExceedingVenueCapacityRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        ShowTicketType existing = new ShowTicketType(show, "Early Bird", "Desc", new BigDecimal("300.00"), 300);
        existing.setTicketTypeId(901L);

        stubLocks(show);
        when(ticketTypeRepository.findByIdAndShowIdWithLock(901L, 50L)).thenReturn(Optional.of(existing));
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCaseAndTicketTypeIdNot(50L, "Early Bird", 901L))
                .thenReturn(false);
        when(ticketTypeRepository.sumTotalQuantityByShowIdExcluding(50L, 901L)).thenReturn(300L);

        UpdateTicketTypeRequest req = new UpdateTicketTypeRequest("Early Bird", "Desc", new BigDecimal("300.00"), 800, null, null);

        InvalidStateTransitionException ex = assertThrows(InvalidStateTransitionException.class, () ->
                ticketTypeService.updateTicketType(50L, 901L, req, 10L, false));
        assertTrue(ex.getMessage().contains("750"));
    }

    @Test
    @DisplayName("Create ticket type rejects invalid sales window (end <= start or after show start)")
    void testInvalidSalesWindowRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        stubLocks(show);
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCase(eq(50L), any())).thenReturn(false);

        Instant t1 = show.getStartsAt().minusSeconds(1000);
        Instant t2 = t1.minusSeconds(100);
        CreateTicketTypeRequest endBeforeStart = new CreateTicketTypeRequest("VIP", null, new BigDecimal("100.00"), 10, t1, t2);
        assertThrows(BadRequestException.class, () -> ticketTypeService.createTicketType(50L, endBeforeStart, 10L, false));

        Instant afterShowStart = show.getStartsAt().plusSeconds(60);
        CreateTicketTypeRequest endAfterShowStart = new CreateTicketTypeRequest("VIP", null, new BigDecimal("100.00"), 10, t1, afterShowStart);
        assertThrows(BadRequestException.class, () -> ticketTypeService.createTicketType(50L, endAfterShowStart, 10L, false));
    }

    @Test
    @DisplayName("Update ticket type locks parent Venue, then Show, then ticket type, and rejects quantity below held + sold")
    void testUpdateQuantityBelowHeldPlusSoldRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        ShowTicketType existing = new ShowTicketType(show, "VIP", "Desc", new BigDecimal("500.00"), 100);
        existing.setTicketTypeId(900L);
        existing.setHeldQuantity(15);
        existing.setSoldQuantity(25);

        stubLocks(show);
        when(ticketTypeRepository.findByIdAndShowIdWithLock(900L, 50L)).thenReturn(Optional.of(existing));
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCaseAndTicketTypeIdNot(50L, "VIP", 900L))
                .thenReturn(false);

        UpdateTicketTypeRequest req = new UpdateTicketTypeRequest("VIP", "Desc", new BigDecimal("500.00"), 39, null, null);

        assertThrows(InvalidStateTransitionException.class, () ->
                ticketTypeService.updateTicketType(50L, 900L, req, 10L, false));

        InOrder order = inOrder(venueRepository, showRepository, ticketTypeRepository);
        order.verify(venueRepository).findByIdWithLock(200L);
        order.verify(showRepository).findByIdWithLock(50L);
        order.verify(ticketTypeRepository).findByIdAndShowIdWithLock(900L, 50L);
    }

    @Test
    @DisplayName("Update ticket type succeeds for Admin on another organizer's show and updates availableQuantity")
    void testUpdateTicketTypeByAdminSucceeds() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        ShowTicketType existing = new ShowTicketType(show, "VIP", "Desc", new BigDecimal("500.00"), 100);
        existing.setTicketTypeId(900L);
        existing.setHeldQuantity(10);
        existing.setSoldQuantity(20);

        stubLocks(show);
        when(ticketTypeRepository.findByIdAndShowIdWithLock(900L, 50L)).thenReturn(Optional.of(existing));
        when(ticketTypeRepository.existsByShow_ShowIdAndTicketNameIgnoreCaseAndTicketTypeIdNot(50L, "vip", 900L))
                .thenReturn(false);
        when(ticketTypeRepository.sumTotalQuantityByShowIdExcluding(50L, 900L)).thenReturn(400L);
        when(ticketTypeRepository.saveAndFlush(any(ShowTicketType.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateTicketTypeRequest req = new UpdateTicketTypeRequest("vip", "Updated", new BigDecimal("550.00"), 200, null, null);

        TicketTypeResponse resp = ticketTypeService.updateTicketType(50L, 900L, req, 999L, true);

        assertEquals("vip", resp.ticketName());
        assertEquals(200, resp.totalQuantity());
        assertEquals(170, resp.availableQuantity());
        assertEquals(new BigDecimal("550.00"), resp.price());
    }

    @Test
    @DisplayName("Organizer ownership check rejects non-owner organizer on create, update, and status toggle")
    void testNonOwnerOrganizerRejected() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        stubLocks(show);

        CreateTicketTypeRequest createReq = new CreateTicketTypeRequest("GA", null, new BigDecimal("50.00"), 100, null, null);
        assertThrows(AccessDeniedException.class, () -> ticketTypeService.createTicketType(50L, createReq, 999L, false));

        UpdateTicketTypeRequest updateReq = new UpdateTicketTypeRequest("GA", null, new BigDecimal("50.00"), 100, null, null);
        assertThrows(AccessDeniedException.class, () -> ticketTypeService.updateTicketType(50L, 900L, updateReq, 999L, false));

        UpdateTicketTypeStatusRequest statusReq = new UpdateTicketTypeStatusRequest(false);
        assertThrows(AccessDeniedException.class, () -> ticketTypeService.updateTicketTypeStatus(50L, 900L, statusReq, 999L, false));
    }

    @Test
    @DisplayName("Activation and deactivation toggle active flag without modifying held or sold quantities")
    void testActivateAndDeactivatePreservesCounters() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        ShowTicketType existing = new ShowTicketType(show, "VIP", "Desc", new BigDecimal("500.00"), 100);
        existing.setTicketTypeId(900L);
        existing.setHeldQuantity(12);
        existing.setSoldQuantity(18);

        when(showRepository.findByIdWithLock(50L)).thenReturn(Optional.of(show));
        when(ticketTypeRepository.findByIdAndShowIdWithLock(900L, 50L)).thenReturn(Optional.of(existing));
        when(ticketTypeRepository.saveAndFlush(any(ShowTicketType.class))).thenAnswer(inv -> inv.getArgument(0));

        TicketTypeResponse deactivated = ticketTypeService.updateTicketTypeStatus(
                50L, 900L, new UpdateTicketTypeStatusRequest(false), 10L, false);
        assertFalse(deactivated.isActive());
        assertEquals(12, deactivated.heldQuantity());
        assertEquals(18, deactivated.soldQuantity());
        assertEquals(70, deactivated.availableQuantity());

        TicketTypeResponse reactivated = ticketTypeService.updateTicketTypeStatus(
                50L, 900L, new UpdateTicketTypeStatusRequest(true), 10L, false);
        assertTrue(reactivated.isActive());
        assertEquals(12, reactivated.heldQuantity());
        assertEquals(18, reactivated.soldQuantity());
    }

    @Test
    @DisplayName("Read visibility hides non-published shows from anonymous (401) and non-owner customers (404), and filters inactive tiers")
    void testVisibilityRules() {
        Show draftShow = buildShow(51L, 10L, 500, Show.ShowStatus.SCHEDULED, Event.EventStatus.DRAFT);
        when(showRepository.findWithDetailsByShowId(51L)).thenReturn(Optional.of(draftShow));

        assertThrows(AuthenticationCredentialsNotFoundException.class, () ->
                ticketTypeService.getTicketTypesForShow(51L, null, false));
        assertThrows(ResourceNotFoundException.class, () ->
                ticketTypeService.getTicketTypesForShow(51L, 999L, false));

        Show pubShow = buildShow(52L, 10L, 500, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        ShowTicketType activeTier = new ShowTicketType(pubShow, "GA", null, new BigDecimal("50.00"), 100);
        activeTier.setTicketTypeId(1L);
        when(showRepository.findWithDetailsByShowId(52L)).thenReturn(Optional.of(pubShow));
        when(ticketTypeRepository.findByShow_ShowIdAndActiveTrueOrderByPriceAscTicketTypeIdAsc(52L))
                .thenReturn(List.of(activeTier));
        when(ticketTypeRepository.findByTicketTypeIdAndShow_ShowIdAndActiveTrue(2L, 52L))
                .thenReturn(Optional.empty());

        List<TicketTypeResponse> publicList = ticketTypeService.getTicketTypesForShow(52L, null, false);
        assertEquals(1, publicList.size());
        assertThrows(ResourceNotFoundException.class, () ->
                ticketTypeService.getTicketTypeById(52L, 2L, 999L, false));
    }

    @Test
    @DisplayName("Multi-row lock helper sorts and deduplicates IDs in ascending ticketTypeId order")
    void testOrderedMultiRowLocking() {
        Show show = buildShow(50L, 10L, 750, Show.ShowStatus.SCHEDULED, Event.EventStatus.PUBLISHED);
        ShowTicketType t10 = new ShowTicketType(show, "A", null, new BigDecimal("10.00"), 50);
        t10.setTicketTypeId(10L);
        ShowTicketType t20 = new ShowTicketType(show, "B", null, new BigDecimal("20.00"), 50);
        t20.setTicketTypeId(20L);
        ShowTicketType t30 = new ShowTicketType(show, "C", null, new BigDecimal("30.00"), 50);
        t30.setTicketTypeId(30L);

        when(ticketTypeRepository.findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L, 20L, 30L)))
                .thenReturn(List.of(t10, t20, t30));

        List<ShowTicketType> locked = ticketTypeService.lockTicketTypesForShowInOrder(50L, List.of(30L, 10L, 20L, 10L));

        assertEquals(3, locked.size());
        verify(ticketTypeRepository).findAllByShowIdAndIdsOrderByIdAscWithLock(50L, List.of(10L, 20L, 30L));
    }
}
