package com.eventsphere;

import com.eventsphere.auth.security.JwtService;
import com.eventsphere.booking.entity.Booking;
import com.eventsphere.booking.entity.BookingItem;
import com.eventsphere.booking.repository.BookingItemRepository;
import com.eventsphere.booking.repository.BookingRepository;
import com.eventsphere.booking.scheduler.BookingExpirationScheduler;
import com.eventsphere.booking.service.BookingExpirationService;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.CategoryRepository;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.entity.ShowTicketType;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.Role;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.entity.UserRole;
import com.eventsphere.user.repository.RoleRepository;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.user.repository.UserRoleRepository;
import com.eventsphere.venue.entity.Venue;
import com.eventsphere.venue.repository.VenueRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "eventsphere.booking.expiration.enabled=false")
@AutoConfigureMockMvc
class Phase6BookingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private ShowRepository showRepository;

    @Autowired
    private TicketTypeRepository ticketTypeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private BookingItemRepository bookingItemRepository;

    @Autowired
    private BookingExpirationService bookingExpirationService;

    @Autowired
    private BookingExpirationScheduler bookingExpirationScheduler;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private final Set<Long> createdBookingIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdTicketTypeIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdShowIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdEventIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdVenueIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdCategoryIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdUserIds = Collections.synchronizedSet(new LinkedHashSet<>());

    @AfterEach
    void tearDown() {
        for (Long showId : createdShowIds) {
            for (Booking booking : bookingRepository.findByShow_ShowId(showId)) {
                createdBookingIds.add(booking.getBookingId());
            }
        }
        for (Long bookingId : createdBookingIds) {
            List<BookingItem> items = bookingItemRepository.findByBooking_BookingId(bookingId);
            if (!items.isEmpty()) {
                bookingItemRepository.deleteAll(items);
            }
            if (bookingRepository.existsById(bookingId)) {
                bookingRepository.deleteById(bookingId);
            }
        }
        createdBookingIds.clear();

        for (Long ticketTypeId : createdTicketTypeIds) {
            if (ticketTypeRepository.existsById(ticketTypeId)) {
                ticketTypeRepository.deleteById(ticketTypeId);
            }
        }
        createdTicketTypeIds.clear();

        for (Long showId : createdShowIds) {
            if (showRepository.existsById(showId)) {
                showRepository.deleteById(showId);
            }
        }
        createdShowIds.clear();

        for (Long eventId : createdEventIds) {
            if (eventRepository.existsById(eventId)) {
                eventRepository.deleteById(eventId);
            }
        }
        createdEventIds.clear();

        for (Long venueId : createdVenueIds) {
            if (venueRepository.existsById(venueId)) {
                venueRepository.deleteById(venueId);
            }
        }
        createdVenueIds.clear();

        for (Long categoryId : createdCategoryIds) {
            if (categoryRepository.existsById(categoryId)) {
                categoryRepository.deleteById(categoryId);
            }
        }
        createdCategoryIds.clear();

        for (Long userId : createdUserIds) {
            List<UserRole> roles = userRoleRepository.findByUser_UserId(userId);
            if (!roles.isEmpty()) {
                userRoleRepository.deleteAll(roles);
            }
            if (userRepository.existsById(userId)) {
                userRepository.deleteById(userId);
            }
        }
        createdUserIds.clear();
    }

    private User createUser(String fullName, String prefix, String roleName) {
        String email = prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "@eventsphere-test.com";
        User user = userRepository.save(new User(fullName, email, passwordEncoder.encode("Password123!"), "+1234567890"));
        createdUserIds.add(user.getUserId());

        Role role = roleRepository.findByRoleName(roleName)
                .or(() -> roleRepository.findByRoleName("ROLE_" + roleName))
                .orElseThrow();
        userRoleRepository.save(new UserRole(user, role));
        return user;
    }

    private String bearer(User user, String... roles) {
        return "Bearer " + jwtService.generateAccessToken(user.getUserId(), user.getEmail(), List.of(roles));
    }

    private Category createCategory(String prefix) {
        Category cat = categoryRepository.save(new Category(prefix + "_" + UUID.randomUUID().toString().substring(0, 8), "Desc"));
        createdCategoryIds.add(cat.getCategoryId());
        return cat;
    }

    private Venue createVenue(User owner, String name, int capacity) {
        Venue venue = venueRepository.save(new Venue(name, "10 Main St", "Nagpur", "MH", "India", "440001", capacity, owner));
        createdVenueIds.add(venue.getVenueId());
        return venue;
    }

    private Event createEvent(User org, Category cat, String title, Event.EventStatus status) {
        Event event = new Event(org, cat, title, "p6-" + UUID.randomUUID().toString().substring(0, 12), "Phase 6 booking event", null);
        event.setStatus(status);
        if (status == Event.EventStatus.PUBLISHED) {
            event.setPublishedAt(Instant.now());
        }
        Event saved = eventRepository.save(event);
        createdEventIds.add(saved.getEventId());
        return saved;
    }

    private Show createShow(Event event, Venue venue, Instant startsAt, Instant endsAt) {
        Show saved = showRepository.save(new Show(event, venue, startsAt, endsAt));
        createdShowIds.add(saved.getShowId());
        return saved;
    }

    private ShowTicketType createTicketType(Show show, String name, String price, int totalQuantity) {
        ShowTicketType type = new ShowTicketType(show, name, "Desc", new BigDecimal(price), totalQuantity);
        ShowTicketType saved = ticketTypeRepository.saveAndFlush(type);
        createdTicketTypeIds.add(saved.getTicketTypeId());
        return saved;
    }

    @Test
    @DisplayName("Complete Phase 6 booking workflow: hold creation, price snapshot, retrieval, isolation, cancellation, and rollback safety")
    void testCompleteBookingWorkflowAndIsolation() throws Exception {
        User organizer = createUser("Org P6", "p6_org", "ORGANIZER");
        User customer1 = createUser("Cust One", "p6_c1", "CUSTOMER");
        User customer2 = createUser("Cust Two", "p6_c2", "CUSTOMER");
        User admin = createUser("Admin P6", "p6_adm", "ADMIN");

        Category cat = createCategory("P6Cat");
        Venue venue = createVenue(organizer, "P6 Arena", 500);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Phase 6 Concert", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(7, ChronoUnit.DAYS), now.plus(7, ChronoUnit.DAYS).plusSeconds(7200));

        ShowTicketType ga = createTicketType(show, "GA", "549.00", 50);
        ShowTicketType vip = createTicketType(show, "VIP", "999.00", 5);

        // 1. Failed booking creation (multi-ticket where VIP exceeds remaining 5) leaves ZERO booking rows & untouched GA heldQuantity
        String failPayload = "{\"showId\":" + show.getShowId()
                + ",\"items\":[{\"ticketTypeId\":" + ga.getTicketTypeId() + ",\"quantity\":4},"
                + "{\"ticketTypeId\":" + vip.getTicketTypeId() + ",\"quantity\":6}]}";
        mockMvc.perform(post("/api/v1/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer1, "CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(failPayload))
                .andExpect(status().isConflict());

        assertEquals(0, bookingRepository.findByShow_ShowId(show.getShowId()).size());
        assertEquals(0, ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow().getHeldQuantity());

        // 2. Customer 1 creates valid booking (2 GA + 1 VIP = 2097.00 INR)
        String okPayload = "{\"showId\":" + show.getShowId()
                + ",\"items\":[{\"ticketTypeId\":" + vip.getTicketTypeId() + ",\"quantity\":1},"
                + "{\"ticketTypeId\":" + ga.getTicketTypeId() + ",\"quantity\":2}]}";
        MvcResult createRes = mockMvc.perform(post("/api/v1/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer1, "CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(okPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("HELD"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.subtotal").value(2097.00))
                .andExpect(jsonPath("$.totalAmount").value(2097.00))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createRes.getResponse().getContentAsString());
        long bookingId = createdJson.get("bookingId").asLong();
        String bookingRef = createdJson.get("bookingReference").asText();
        createdBookingIds.add(bookingId);

        assertEquals(2, ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow().getHeldQuantity());
        assertEquals(48, ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow().getAvailableQuantity());
        assertEquals(1, ticketTypeRepository.findById(vip.getTicketTypeId()).orElseThrow().getHeldQuantity());

        // 3. Organizer increases GA price to 799.00 -> existing BookingItem snapshot stays at 549.00
        mockMvc.perform(put("/api/v1/shows/" + show.getShowId() + "/ticket-types/" + ga.getTicketTypeId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(organizer, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"GA\",\"price\":799.00,\"totalQuantity\":50}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer1, "CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(2097.00))
                .andExpect(jsonPath("$.items[0].unitPrice").value(549.00));

        // 4. Customer isolation: Customer 2 gets 404 on reads & 403 on cancel; Admin gets 200 on read
        mockMvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer2, "CUSTOMER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/bookings/reference/" + bookingRef)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer2, "CUSTOMER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer2, "CUSTOMER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/bookings/reference/" + bookingRef)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingReference").value(bookingRef));

        // 5. My bookings pagination with status filter & constant SQL query count (no N+1)
        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        Statistics stats = sessionFactory.getStatistics();
        boolean prevStats = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            mockMvc.perform(get("/api/v1/bookings")
                            .param("status", "HELD")
                            .header(HttpHeaders.AUTHORIZATION, bearer(customer1, "CUSTOMER")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].totalTickets").value(3));
            // 3 auth filter queries (user, user_roles, roles) + <=3 booking/batch-sum queries = <=6 total
            assertTrue(stats.getPrepareStatementCount() <= 6,
                    "Expected constant SQL statements (<=6 incl. auth) for getMyBookings, executed " + stats.getPrepareStatementCount());
        } finally {
            stats.setStatisticsEnabled(prevStats);
        }

        // 6. Customer 1 cancels HELD booking -> transitions to CANCELLED and restores heldQuantity to 0
        mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer1, "CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals(0, ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow().getHeldQuantity());
        assertEquals(0, ticketTypeRepository.findById(vip.getTicketTypeId()).orElseThrow().getHeldQuantity());

        // Repeated cancellation fails cleanly with 409 and does not alter heldQuantity
        mockMvc.perform(post("/api/v1/bookings/" + bookingId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer1, "CUSTOMER")))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Concurrent booking requests cannot oversell remaining tickets and produce unique booking references")
    void testConcurrentLastTicketsReservation() throws Exception {
        User organizer = createUser("Org Conc", "p6_corg", "ORGANIZER");
        Category cat = createCategory("P6ConcCat");
        Venue venue = createVenue(organizer, "Conc Arena", 100);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Last Ticket Concert", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(5, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS).plusSeconds(3600));
        ShowTicketType vip = createTicketType(show, "Limited VIP", "1500.00", 5);

        int threads = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        AtomicInteger createdCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        Set<String> refs = Collections.synchronizedSet(new HashSet<>());
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            User cust = createUser("Race Buyer " + i, "p6_buyer" + i, "CUSTOMER");
            String token = bearer(cust, "CUSTOMER");
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                String payload = "{\"showId\":" + show.getShowId()
                        + ",\"items\":[{\"ticketTypeId\":" + vip.getTicketTypeId() + ",\"quantity\":3}]}";
                MvcResult res = mockMvc.perform(post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn();
                int code = res.getResponse().getStatus();
                if (code == 201) {
                    createdCount.incrementAndGet();
                    JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
                    createdBookingIds.add(json.get("bookingId").asLong());
                    refs.add(json.get("bookingReference").asText());
                } else if (code == 409) {
                    conflictCount.incrementAndGet();
                } else {
                    throw new AssertionError("Unexpected status: " + code + " body=" + res.getResponse().getContentAsString());
                }
                return null;
            }));
        }

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();

        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        executor.shutdown();

        assertEquals(1, createdCount.get());
        assertEquals(4, conflictCount.get());
        assertEquals(1, refs.size());

        ShowTicketType updated = ticketTypeRepository.findById(vip.getTicketTypeId()).orElseThrow();
        assertEquals(3, updated.getHeldQuantity());
        assertEquals(2, updated.getAvailableQuantity());
    }

    @Test
    @DisplayName("Expired HELD query returns bounded batch ordered by expiry and confirmed bookings cannot be cancelled")
    void testExpiredBookingBatchLookupAndConfirmedCancelRejection() throws Exception {
        User organizer = createUser("Org Exp", "p6_eorg", "ORGANIZER");
        User customer = createUser("Cust Exp", "p6_ecust", "CUSTOMER");
        Category cat = createCategory("P6ExpCat");
        Venue venue = createVenue(organizer, "Exp Arena", 200);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Expiry Check Event", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(6, ChronoUnit.DAYS), now.plus(6, ChronoUnit.DAYS).plusSeconds(3600));

        Booking exp1 = bookingRepository.saveAndFlush(new Booking(
                "BK-EXPBATCH1", customer, show, new BigDecimal("100.00"), new BigDecimal("100.00"), "INR", now.minusSeconds(120)));
        createdBookingIds.add(exp1.getBookingId());
        Booking exp2 = bookingRepository.saveAndFlush(new Booking(
                "BK-EXPBATCH2", customer, show, new BigDecimal("100.00"), new BigDecimal("100.00"), "INR", now.minusSeconds(60)));
        createdBookingIds.add(exp2.getBookingId());
        Booking activeHold = bookingRepository.saveAndFlush(new Booking(
                "BK-ACTIVEHOLD", customer, show, new BigDecimal("100.00"), new BigDecimal("100.00"), "INR", now.plusSeconds(600)));
        createdBookingIds.add(activeHold.getBookingId());

        List<Long> bounded = bookingRepository.findExpiredBookingIds(Booking.BookingStatus.HELD, now, PageRequest.of(0, 1));
        assertEquals(1, bounded.size());
        assertEquals(exp1.getBookingId(), bounded.get(0));

        Booking confirmed = new Booking(
                "BK-CONFIRMED", customer, show, new BigDecimal("100.00"), new BigDecimal("100.00"), "INR", now.plusSeconds(600));
        confirmed.setStatus(Booking.BookingStatus.CONFIRMED);
        confirmed.setConfirmedAt(now);
        Booking savedConfirmed = bookingRepository.saveAndFlush(confirmed);
        createdBookingIds.add(savedConfirmed.getBookingId());

        mockMvc.perform(post("/api/v1/bookings/" + savedConfirmed.getBookingId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER")))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Scheduler expires overdue HELD bookings idempotently and preserves unexpired and CONFIRMED holds")
    void testSchedulerExpiresOverdueHoldsIdempotently() {
        User organizer = createUser("Org Sched", "p6_sorg", "ORGANIZER");
        User customer = createUser("Cust Sched", "p6_scust", "CUSTOMER");
        Category cat = createCategory("P6SchedCat");
        Venue venue = createVenue(organizer, "Sched Arena", 500);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Scheduler Test Event", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(5, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS).plusSeconds(7200));

        ShowTicketType ga = createTicketType(show, "GA", "500.00", 20);
        ga.setHeldQuantity(6);
        ga = ticketTypeRepository.saveAndFlush(ga);

        ShowTicketType vip = createTicketType(show, "VIP", "1000.00", 15);
        vip.setHeldQuantity(3);
        vip.setSoldQuantity(5);
        vip = ticketTypeRepository.saveAndFlush(vip);

        Booking exp1 = bookingRepository.saveAndFlush(new Booking(
                "BK-SCH-E1", customer, show, new BigDecimal("1000.00"), new BigDecimal("1000.00"), "INR", now.minusSeconds(120)));
        createdBookingIds.add(exp1.getBookingId());
        bookingItemRepository.saveAndFlush(new BookingItem(exp1, show, ga, 2, new BigDecimal("500.00"), new BigDecimal("1000.00")));

        Booking exp2 = bookingRepository.saveAndFlush(new Booking(
                "BK-SCH-E2", customer, show, new BigDecimal("3000.00"), new BigDecimal("3000.00"), "INR", now.minusSeconds(60)));
        createdBookingIds.add(exp2.getBookingId());
        bookingItemRepository.saveAndFlush(new BookingItem(exp2, show, vip, 3, new BigDecimal("1000.00"), new BigDecimal("3000.00")));

        Booking active = bookingRepository.saveAndFlush(new Booking(
                "BK-SCH-ACT", customer, show, new BigDecimal("2000.00"), new BigDecimal("2000.00"), "INR", now.plusSeconds(600)));
        createdBookingIds.add(active.getBookingId());
        bookingItemRepository.saveAndFlush(new BookingItem(active, show, ga, 4, new BigDecimal("500.00"), new BigDecimal("2000.00")));

        Booking confirmed = new Booking(
                "BK-SCH-CONF", customer, show, new BigDecimal("5000.00"), new BigDecimal("5000.00"), "INR", now.minusSeconds(300));
        confirmed.setStatus(Booking.BookingStatus.CONFIRMED);
        confirmed.setConfirmedAt(now.minusSeconds(400));
        confirmed = bookingRepository.saveAndFlush(confirmed);
        createdBookingIds.add(confirmed.getBookingId());
        bookingItemRepository.saveAndFlush(new BookingItem(confirmed, show, vip, 5, new BigDecimal("1000.00"), new BigDecimal("5000.00")));

        int firstSweep = bookingExpirationScheduler.expireOverdueBookings();
        assertEquals(2, firstSweep);

        assertEquals(Booking.BookingStatus.EXPIRED, bookingRepository.findById(exp1.getBookingId()).orElseThrow().getStatus());
        assertEquals(Booking.BookingStatus.EXPIRED, bookingRepository.findById(exp2.getBookingId()).orElseThrow().getStatus());
        assertEquals(Booking.BookingStatus.HELD, bookingRepository.findById(active.getBookingId()).orElseThrow().getStatus());
        assertEquals(Booking.BookingStatus.CONFIRMED, bookingRepository.findById(confirmed.getBookingId()).orElseThrow().getStatus());

        ShowTicketType updatedGa = ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow();
        ShowTicketType updatedVip = ticketTypeRepository.findById(vip.getTicketTypeId()).orElseThrow();
        assertEquals(4, updatedGa.getHeldQuantity());
        assertEquals(0, updatedVip.getHeldQuantity());
        assertEquals(5, updatedVip.getSoldQuantity());

        assertEquals(0, bookingExpirationScheduler.expireOverdueBookings());
        assertEquals(4, ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow().getHeldQuantity());
    }

    @Test
    @DisplayName("Concurrent expiration vs customer cancel releases inventory exactly once without double release")
    void testConcurrentExpirationVsCancelReleasesInventoryOnce() throws Exception {
        User organizer = createUser("Org RaceExp", "p6_rorg", "ORGANIZER");
        User customer = createUser("Cust RaceExp", "p6_rcust", "CUSTOMER");
        Category cat = createCategory("P6RaceExpCat");
        Venue venue = createVenue(organizer, "RaceExp Arena", 200);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Cancel vs Expiry Race", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(5, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS).plusSeconds(3600));

        ShowTicketType ga = createTicketType(show, "GA", "500.00", 10);
        ga.setHeldQuantity(4);
        ga = ticketTypeRepository.saveAndFlush(ga);

        Booking booking = bookingRepository.saveAndFlush(new Booking(
                "BK-RACE-EXP", customer, show, new BigDecimal("2000.00"), new BigDecimal("2000.00"), "INR", now.minusSeconds(30)));
        createdBookingIds.add(booking.getBookingId());
        bookingItemRepository.saveAndFlush(new BookingItem(booking, show, ga, 4, new BigDecimal("500.00"), new BigDecimal("2000.00")));

        String token = bearer(customer, "CUSTOMER");
        int totalThreads = 6;
        ExecutorService executor = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger transitionsCompleted = new AtomicInteger(0);
        AtomicInteger skippedOrConflict = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < totalThreads; i++) {
            final boolean runExpiration = (i % 2 == 0);
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                if (runExpiration) {
                    if (bookingExpirationService.expireBookingInNewTransaction(booking.getBookingId())) {
                        transitionsCompleted.incrementAndGet();
                    } else {
                        skippedOrConflict.incrementAndGet();
                    }
                } else {
                    MvcResult res = mockMvc.perform(post("/api/v1/bookings/" + booking.getBookingId() + "/cancel")
                                    .header(HttpHeaders.AUTHORIZATION, token))
                            .andReturn();
                    int code = res.getResponse().getStatus();
                    if (code == 200) {
                        transitionsCompleted.incrementAndGet();
                    } else if (code == 409) {
                        skippedOrConflict.incrementAndGet();
                    } else {
                        throw new AssertionError("Unexpected cancel status: " + code);
                    }
                }
                return null;
            }));
        }

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        executor.shutdown();

        assertEquals(1, transitionsCompleted.get());
        assertEquals(totalThreads - 1, skippedOrConflict.get());
        assertEquals(Booking.BookingStatus.EXPIRED, bookingRepository.findById(booking.getBookingId()).orElseThrow().getStatus());
        assertEquals(0, ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow().getHeldQuantity());
    }

    @Test
    @DisplayName("Concurrent opposite-order multi-tier reservations never deadlock and never oversell")
    void testOppositeOrderMultiTicketReservationsNoDeadlock() throws Exception {
        User organizer = createUser("Org Opp", "p6_oorg", "ORGANIZER");
        Category cat = createCategory("P6OppCat");
        Venue venue = createVenue(organizer, "Opp Arena", 500);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Deadlock Prevention Event", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(5, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS).plusSeconds(3600));

        ShowTicketType ga = createTicketType(show, "GA", "500.00", 4);
        ShowTicketType vip = createTicketType(show, "VIP", "1000.00", 4);

        int threads = 6;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger createdCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final boolean gaFirst = (i % 2 == 0);
            User cust = createUser("Opp Buyer " + i, "p6_ob" + i, "CUSTOMER");
            String token = bearer(cust, "CUSTOMER");
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                String itemA = "{\"ticketTypeId\":" + ga.getTicketTypeId() + ",\"quantity\":2}";
                String itemB = "{\"ticketTypeId\":" + vip.getTicketTypeId() + ",\"quantity\":2}";
                String itemsJson = gaFirst ? ("[" + itemA + "," + itemB + "]") : ("[" + itemB + "," + itemA + "]");
                MvcResult res = mockMvc.perform(post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"showId\":" + show.getShowId() + ",\"items\":" + itemsJson + "}"))
                        .andReturn();
                int code = res.getResponse().getStatus();
                if (code == 201) {
                    createdCount.incrementAndGet();
                    JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
                    createdBookingIds.add(json.get("bookingId").asLong());
                } else if (code == 409) {
                    conflictCount.incrementAndGet();
                } else {
                    throw new AssertionError("Unexpected status: " + code + " body=" + res.getResponse().getContentAsString());
                }
                return null;
            }));
        }

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        executor.shutdown();

        assertEquals(2, createdCount.get());
        assertEquals(4, conflictCount.get());
        assertEquals(4, ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow().getHeldQuantity());
        assertEquals(4, ticketTypeRepository.findById(vip.getTicketTypeId()).orElseThrow().getHeldQuantity());
    }

    @Test
    @DisplayName("Show and Event cancellation protect CONFIRMED bookings (409), release HELD holds, and serialize safely against concurrent bookings")
    void testShowAndEventCancellationBookingSafetyAndConcurrency() throws Exception {
        User organizer = createUser("Org CancelSafety", "p6_csorg", "ORGANIZER");
        User customer = createUser("Cust CancelSafety", "p6_cscust", "CUSTOMER");
        Category cat = createCategory("P6CSCat");
        Venue venue = createVenue(organizer, "Cancel Safety Hall", 500);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Cancel Safety Event", Event.EventStatus.PUBLISHED);
        Show show1 = createShow(event, venue, now.plus(4, ChronoUnit.DAYS), now.plus(4, ChronoUnit.DAYS).plusSeconds(3600));
        Show show2 = createShow(event, venue, now.plus(5, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS).plusSeconds(3600));

        ShowTicketType s1Ga = createTicketType(show1, "GA1", "400.00", 20);
        ShowTicketType s2Ga = createTicketType(show2, "GA2", "400.00", 20);

        String orgToken = bearer(organizer, "ORGANIZER", "CUSTOMER");
        String custToken = bearer(customer, "CUSTOMER");

        // 1. Confirmed booking on show1 blocks both show1 cancellation and whole-event cancellation
        Booking confBooking = new Booking(
                "BK-CS-CONF", customer, show1, new BigDecimal("400.00"), new BigDecimal("400.00"), "INR", now.plusSeconds(600));
        confBooking.setStatus(Booking.BookingStatus.CONFIRMED);
        confBooking.setConfirmedAt(now);
        confBooking = bookingRepository.saveAndFlush(confBooking);
        createdBookingIds.add(confBooking.getBookingId());

        mockMvc.perform(post("/api/v1/shows/" + show1.getShowId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, orgToken))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/events/" + event.getEventId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, orgToken))
                .andExpect(status().isConflict());

        // 2. Concurrent race between Show 2 cancellation and new bookings on Show 2 leaves ZERO stranded HELD bookings
        ExecutorService executor = Executors.newFixedThreadPool(4);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        futures.add(executor.submit(() -> {
            ready.countDown();
            start.await();
            mockMvc.perform(post("/api/v1/shows/" + show2.getShowId() + "/cancel")
                            .header(HttpHeaders.AUTHORIZATION, orgToken))
                    .andExpect(status().isOk());
            return null;
        }));

        for (int i = 0; i < 3; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                MvcResult res = mockMvc.perform(post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, custToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"showId\":" + show2.getShowId()
                                        + ",\"items\":[{\"ticketTypeId\":" + s2Ga.getTicketTypeId() + ",\"quantity\":2}]}"))
                        .andReturn();
                int code = res.getResponse().getStatus();
                if (code == 201) {
                    JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
                    createdBookingIds.add(json.get("bookingId").asLong());
                } else if (code != 409) {
                    throw new AssertionError("Unexpected status during show cancel race: " + code);
                }
                return null;
            }));
        }

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        executor.shutdown();

        assertEquals(Show.ShowStatus.CANCELLED, showRepository.findById(show2.getShowId()).orElseThrow().getStatus());
        assertEquals(0, ticketTypeRepository.findById(s2Ga.getTicketTypeId()).orElseThrow().getHeldQuantity());
        long remainingHeldOnShow2 = bookingRepository.findByShow_ShowId(show2.getShowId()).stream()
                .filter(b -> b.getStatus() == Booking.BookingStatus.HELD)
                .count();
        assertEquals(0, remainingHeldOnShow2);

        // Clean up confirmed booking state so we can verify Event cancel vs concurrent booking race on a fresh event
        Event raceEvent = createEvent(organizer, cat, "Event Cancel Race", Event.EventStatus.PUBLISHED);
        Show raceShow = createShow(raceEvent, venue, now.plus(6, ChronoUnit.DAYS), now.plus(6, ChronoUnit.DAYS).plusSeconds(3600));
        ShowTicketType raceGa = createTicketType(raceShow, "RGA", "450.00", 20);

        ExecutorService eventExec = Executors.newFixedThreadPool(4);
        CountDownLatch eventReady = new CountDownLatch(4);
        CountDownLatch eventStart = new CountDownLatch(1);
        List<Future<?>> eventFutures = new ArrayList<>();

        eventFutures.add(eventExec.submit(() -> {
            eventReady.countDown();
            eventStart.await();
            mockMvc.perform(post("/api/v1/events/" + raceEvent.getEventId() + "/cancel")
                            .header(HttpHeaders.AUTHORIZATION, orgToken))
                    .andExpect(status().isOk());
            return null;
        }));

        for (int i = 0; i < 3; i++) {
            eventFutures.add(eventExec.submit(() -> {
                eventReady.countDown();
                eventStart.await();
                MvcResult res = mockMvc.perform(post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, custToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"showId\":" + raceShow.getShowId()
                                        + ",\"items\":[{\"ticketTypeId\":" + raceGa.getTicketTypeId() + ",\"quantity\":2}]}"))
                        .andReturn();
                int code = res.getResponse().getStatus();
                if (code == 201) {
                    JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
                    createdBookingIds.add(json.get("bookingId").asLong());
                } else if (code != 409) {
                    throw new AssertionError("Unexpected status during event cancel race: " + code);
                }
                return null;
            }));
        }

        assertTrue(eventReady.await(10, TimeUnit.SECONDS));
        eventStart.countDown();
        for (Future<?> f : eventFutures) {
            f.get(30, TimeUnit.SECONDS);
        }
        eventExec.shutdown();

        assertEquals(Event.EventStatus.CANCELLED, eventRepository.findById(raceEvent.getEventId()).orElseThrow().getStatus());
        assertEquals(0, ticketTypeRepository.findById(raceGa.getTicketTypeId()).orElseThrow().getHeldQuantity());
        long remainingHeldOnRaceEvent = bookingRepository.findByShow_ShowId(raceShow.getShowId()).stream()
                .filter(b -> b.getStatus() == Booking.BookingStatus.HELD)
                .count();
        assertEquals(0, remainingHeldOnRaceEvent);
        assertEquals(0, ticketTypeRepository.findById(s1Ga.getTicketTypeId()).orElseThrow().getHeldQuantity());
    }

    @Test
    @DisplayName("Concurrent ticket price/capacity update and booking creation serialize without deadlock and snapshot committed price")
    void testConcurrentTicketUpdateVsBookingCreation() throws Exception {
        User organizer = createUser("Org PriceRace", "p6_porg", "ORGANIZER");
        User customer = createUser("Cust PriceRace", "p6_pcust", "CUSTOMER");
        Category cat = createCategory("P6PriceCat");
        Venue venue = createVenue(organizer, "Price Hall", 200);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(organizer, cat, "Price Update Race", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(6, ChronoUnit.DAYS), now.plus(6, ChronoUnit.DAYS).plusSeconds(3600));
        ShowTicketType ga = createTicketType(show, "GA", "500.00", 50);

        String orgToken = bearer(organizer, "ORGANIZER", "CUSTOMER");
        String custToken = bearer(customer, "CUSTOMER");

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger bookedUnitPrice = new AtomicInteger(0);

        Future<?> updater = executor.submit(() -> {
            ready.countDown();
            start.await();
            mockMvc.perform(put("/api/v1/shows/" + show.getShowId() + "/ticket-types/" + ga.getTicketTypeId())
                            .header(HttpHeaders.AUTHORIZATION, orgToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"ticketName\":\"GA\",\"description\":\"Updated\",\"price\":750.00,\"totalQuantity\":60}"))
                    .andExpect(status().isOk());
            return null;
        });

        Future<?> booker = executor.submit(() -> {
            ready.countDown();
            start.await();
            MvcResult res = mockMvc.perform(post("/api/v1/bookings")
                            .header(HttpHeaders.AUTHORIZATION, custToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"showId\":" + show.getShowId()
                                    + ",\"items\":[{\"ticketTypeId\":" + ga.getTicketTypeId() + ",\"quantity\":2}]}"))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
            createdBookingIds.add(json.get("bookingId").asLong());
            bookedUnitPrice.set(json.get("items").get(0).get("unitPrice").asInt());
            return null;
        });

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();
        updater.get(30, TimeUnit.SECONDS);
        booker.get(30, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue(bookedUnitPrice.get() == 500 || bookedUnitPrice.get() == 750);
        ShowTicketType finalState = ticketTypeRepository.findById(ga.getTicketTypeId()).orElseThrow();
        assertEquals(60, finalState.getTotalQuantity());
        assertEquals(2, finalState.getHeldQuantity());
    }
}
