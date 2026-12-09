package com.eventsphere;

import com.eventsphere.auth.security.JwtService;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.CategoryRepository;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.inventory.repository.TicketTypeRepository;
import com.eventsphere.inventory.service.TicketTypeService;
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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Phase5TicketTypeIntegrationTest {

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
    private TicketTypeService ticketTypeService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private final Set<Long> createdTicketTypeIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdShowIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdEventIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdVenueIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdCategoryIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<Long> createdUserIds = Collections.synchronizedSet(new LinkedHashSet<>());

    @AfterEach
    void tearDown() {
        for (Long showId : createdShowIds) {
            List<ShowTicketType> tiers = ticketTypeRepository.findByShow_ShowIdOrderByPriceAscTicketTypeIdAsc(showId);
            if (!tiers.isEmpty()) {
                ticketTypeRepository.deleteAll(tiers);
            }
        }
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

    private String bearer(User user, String role) {
        return "Bearer " + jwtService.generateAccessToken(user.getUserId(), user.getEmail(), List.of(role));
    }

    private Category createCategory(String prefix) {
        Category cat = new Category(prefix + "_" + UUID.randomUUID().toString().substring(0, 8), "Desc");
        Category saved = categoryRepository.save(cat);
        createdCategoryIds.add(saved.getCategoryId());
        return saved;
    }

    private Venue createVenue(User owner, String name, int capacity) {
        Venue venue = venueRepository.save(new Venue(name, "10 Main St", "Nagpur", "MH", "India", "440001", capacity, owner));
        createdVenueIds.add(venue.getVenueId());
        return venue;
    }

    private Event createEvent(User org, Category cat, String title, Event.EventStatus status) {
        String slug = "p5-" + UUID.randomUUID().toString().substring(0, 12);
        Event event = new Event(org, cat, title, slug, "Phase 5 test event", null);
        event.setStatus(status);
        if (status == Event.EventStatus.PUBLISHED) {
            event.setPublishedAt(Instant.now());
        }
        Event saved = eventRepository.save(event);
        createdEventIds.add(saved.getEventId());
        return saved;
    }

    private Show createShow(Event event, Venue venue, Instant startsAt, Instant endsAt, Show.ShowStatus status) {
        Show show = new Show(event, venue, startsAt, endsAt);
        show.setStatus(status);
        Show saved = showRepository.save(show);
        createdShowIds.add(saved.getShowId());
        return saved;
    }

    @Test
    @DisplayName("Complete ticket type lifecycle, authorization, visibility, cross-show isolation, and capacity enforcement")
    void testCompleteTicketTypeWorkflow() throws Exception {
        User owner = createUser("Owner Org", "p5_org1", "ORGANIZER");
        User otherOrg = createUser("Other Org", "p5_org2", "ORGANIZER");
        User customer = createUser("Cust User", "p5_cust", "CUSTOMER");
        User admin = createUser("Admin User", "p5_admin", "ADMIN");

        Category cat = createCategory("P5Cat");
        Venue venue = createVenue(owner, "P5 Arena", 750);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event publishedEvent = createEvent(owner, cat, "Published Summit", Event.EventStatus.PUBLISHED);
        Show pubShow = createShow(publishedEvent, venue, now.plus(5, ChronoUnit.DAYS), now.plus(5, ChronoUnit.DAYS).plusSeconds(7200), Show.ShowStatus.SCHEDULED);
        Show otherShow = createShow(publishedEvent, venue, now.plus(6, ChronoUnit.DAYS), now.plus(6, ChronoUnit.DAYS).plusSeconds(7200), Show.ShowStatus.SCHEDULED);

        Event draftEvent = createEvent(owner, cat, "Draft Expo", Event.EventStatus.DRAFT);
        Show draftShow = createShow(draftEvent, venue, now.plus(7, ChronoUnit.DAYS), now.plus(7, ChronoUnit.DAYS).plusSeconds(7200), Show.ShowStatus.SCHEDULED);

        // 1. Anonymous & customer cannot create ticket types
        String createVipJson = "{\"ticketName\":\"VIP\",\"description\":\"Front row\",\"price\":999.50,\"totalQuantity\":300}";
        mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createVipJson))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createVipJson))
                .andExpect(status().isForbidden());

        // 2. Other organizer cannot modify owner's show
        mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherOrg, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createVipJson))
                .andExpect(status().isForbidden());

        // 3. Owner creates VIP (300) and Early Bird (300)
        MvcResult vipRes = mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createVipJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ticketName").value("VIP"))
                .andExpect(jsonPath("$.price").value(999.50))
                .andExpect(jsonPath("$.totalQuantity").value(300))
                .andExpect(jsonPath("$.heldQuantity").value(0))
                .andExpect(jsonPath("$.soldQuantity").value(0))
                .andExpect(jsonPath("$.availableQuantity").value(300))
                .andExpect(jsonPath("$.isActive").value(true))
                .andReturn();
        long vipId = objectMapper.readTree(vipRes.getResponse().getContentAsString()).get("ticketTypeId").asLong();
        createdTicketTypeIds.add(vipId);

        MvcResult ebRes = mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"Early Bird\",\"price\":499.00,\"totalQuantity\":300}"))
                .andExpect(status().isCreated())
                .andReturn();
        long ebId = objectMapper.readTree(ebRes.getResponse().getContentAsString()).get("ticketTypeId").asLong();
        createdTicketTypeIds.add(ebId);

        // 4. Case-insensitive duplicate rejected (vip vs VIP)
        mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"vip\",\"price\":100.00,\"totalQuantity\":10}"))
                .andExpect(status().isConflict());

        // 5. Missing show returns 404 on create and 401/404 on read
        mockMvc.perform(post("/api/v1/shows/9999999/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createVipJson))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/shows/9999999/ticket-types"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/shows/9999999/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER")))
                .andExpect(status().isNotFound());

        // 6. Deactivate VIP and verify inactive tier STILL counts toward venue capacity (600 + 200 = 800 > 750 -> 409 Conflict)
        mockMvc.perform(patch("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types/" + vipId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));

        mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"Standard\",\"price\":250.00,\"totalQuantity\":200}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value(containsString("750")));
        assertEquals(600L, ticketTypeRepository.sumTotalQuantityByShowId(pubShow.getShowId()));

        // Negative price and invalid sales window remain HTTP 400 Bad Request
        mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"Invalid Price\",\"price\":-10.00,\"totalQuantity\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        Instant badWindowStart = pubShow.getStartsAt().minusSeconds(600);
        Instant badWindowEnd = badWindowStart.minusSeconds(300);
        mockMvc.perform(post("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"Bad Window\",\"price\":100.00,\"totalQuantity\":10,\"salesStartAt\":\""
                                + badWindowStart + "\",\"salesEndAt\":\"" + badWindowEnd + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 7. Visibility: public & customer only see Early Bird (active), owner & admin see both
        mockMvc.perform(get("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[*].ticketName", hasItem("Early Bird")))
                .andExpect(jsonPath("$[*].ticketName", not(hasItem("VIP"))));

        mockMvc.perform(get("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types/" + vipId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER")))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types/" + vipId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));

        // 8. Draft show visibility: anonymous 401, non-owner 404, owner 200
        mockMvc.perform(get("/api/v1/shows/" + draftShow.getShowId() + "/ticket-types"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/shows/" + draftShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/shows/" + draftShow.getShowId() + "/ticket-types")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER")))
                .andExpect(status().isOk());

        // 9. Cross-show isolation & missing ticket type
        mockMvc.perform(get("/api/v1/shows/" + otherShow.getShowId() + "/ticket-types/" + ebId))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/v1/shows/" + otherShow.getShowId() + "/ticket-types/" + ebId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"Early Bird\",\"price\":499.00,\"totalQuantity\":300}"))
                .andExpect(status().isNotFound());

        // 10. Admin can update & reactivate VIP, and quantity reduction below held+sold fails cleanly
        mockMvc.perform(put("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types/" + vipId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"VIP Updated\",\"description\":\"Front VIP\",\"price\":1200.00,\"totalQuantity\":400}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketName").value("VIP Updated"))
                .andExpect(jsonPath("$.totalQuantity").value(400))
                .andExpect(jsonPath("$.availableQuantity").value(400));

        // Increasing Early Bird (300 -> 800) with VIP Updated (400) exceeds capacity (750) -> 409 Conflict & DB unchanged
        mockMvc.perform(put("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types/" + ebId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"Early Bird\",\"price\":499.00,\"totalQuantity\":800}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value(containsString("750")));
        assertEquals(300, ticketTypeRepository.findById(ebId).orElseThrow().getTotalQuantity());
        assertEquals(700L, ticketTypeRepository.sumTotalQuantityByShowId(pubShow.getShowId()));

        // Simulate committed inventory in DB and verify organizer cannot reduce below held+sold
        ShowTicketType entity = ticketTypeRepository.findById(vipId).orElseThrow();
        entity.setHeldQuantity(50);
        entity.setSoldQuantity(100);
        ticketTypeRepository.saveAndFlush(entity);

        mockMvc.perform(put("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types/" + vipId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketName\":\"VIP Updated\",\"description\":\"Front VIP\",\"price\":1200.00,\"totalQuantity\":140}"))
                .andExpect(status().isConflict());

        // Deactivate preserves held & sold counters
        mockMvc.perform(patch("/api/v1/shows/" + pubShow.getShowId() + "/ticket-types/" + vipId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.heldQuantity").value(50))
                .andExpect(jsonPath("$.soldQuantity").value(100))
                .andExpect(jsonPath("$.availableQuantity").value(250));

        // 11. Existing Event Discovery & Show endpoints remain functional
        mockMvc.perform(get("/api/v1/events/" + publishedEvent.getEventId() + "/shows"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/api/v1/events").param("q", "Published Summit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].eventId").value(publishedEvent.getEventId()));
    }

    @Test
    @DisplayName("Concurrent ticket type allocations cannot exceed venue capacity under real PostgreSQL pessimistic locking")
    void testConcurrentAllocationsCannotExceedVenueCapacity() throws Exception {
        User owner = createUser("Concurrency Org", "p5_conc", "ORGANIZER");
        Category cat = createCategory("P5ConcCat");
        Venue venue = createVenue(owner, "Conc Venue", 750);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(owner, cat, "Concurrent Allocation Event", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(10, ChronoUnit.DAYS), now.plus(10, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);

        String ownerToken = bearer(owner, "ORGANIZER");

        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);

        AtomicInteger createdCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            futures.add(executor.submit(() -> {
                readyLatch.countDown();
                startLatch.await();
                // Each request asks for 300 of 750 total capacity -> at most 2 can succeed (600 <= 750), 3 must fail!
                String payload = "{\"ticketName\":\"Tier-" + idx + "\",\"price\":200.00,\"totalQuantity\":300}";
                MvcResult result = mockMvc.perform(post("/api/v1/shows/" + show.getShowId() + "/ticket-types")
                                .header(HttpHeaders.AUTHORIZATION, ownerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn();
                int statusCode = result.getResponse().getStatus();
                if (statusCode == 201) {
                    createdCount.incrementAndGet();
                    JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
                    createdTicketTypeIds.add(json.get("ticketTypeId").asLong());
                } else if (statusCode == 409) {
                    rejectedCount.incrementAndGet();
                } else {
                    throw new AssertionError("Unexpected HTTP status during concurrent allocation: " + statusCode
                            + " body=" + result.getResponse().getContentAsString());
                }
                return null;
            }));
        }

        assertTrue(readyLatch.await(10, TimeUnit.SECONDS));
        startLatch.countDown();

        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        executor.shutdown();

        assertEquals(2, createdCount.get(), "Exactly 2 allocations of 300 fit inside 750 venue capacity");
        assertEquals(3, rejectedCount.get(), "Remaining 3 concurrent allocations must be rejected");

        long totalAllocatedInDb = ticketTypeRepository.sumTotalQuantityByShowId(show.getShowId());
        assertEquals(600L, totalAllocatedInDb);
        assertTrue(totalAllocatedInDb <= venue.getCapacity());
    }

    @Test
    @DisplayName("Listing ticket types executes constant queries without N+1 problem and ordered locking locks ascending IDs")
    void testNoNPlusOneAndOrderedLocking() throws Exception {
        User owner = createUser("Perf Org", "p5_perf", "ORGANIZER");
        Category cat = createCategory("P5PerfCat");
        Venue venue = createVenue(owner, "Perf Venue", 1000);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(owner, cat, "Perf Event", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(8, ChronoUnit.DAYS), now.plus(8, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);

        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ShowTicketType tier = new ShowTicketType(show, "Tier " + i, "Desc " + i, new BigDecimal(100 + i * 50), 50);
            ShowTicketType saved = ticketTypeRepository.saveAndFlush(tier);
            createdTicketTypeIds.add(saved.getTicketTypeId());
            ids.add(saved.getTicketTypeId());
        }

        List<Long> reversedIds = List.of(ids.get(4), ids.get(1), ids.get(3), ids.get(0), ids.get(2));
        List<ShowTicketType> locked = ticketTypeService.lockTicketTypesForShowInOrder(show.getShowId(), reversedIds);
        assertEquals(5, locked.size());
        for (int i = 1; i < locked.size(); i++) {
            assertTrue(locked.get(i - 1).getTicketTypeId() < locked.get(i).getTicketTypeId());
        }

        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        Statistics statistics = sessionFactory.getStatistics();
        boolean prev = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        try {
            mockMvc.perform(get("/api/v1/shows/" + show.getShowId() + "/ticket-types"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(5));

            long statements = statistics.getPrepareStatementCount();
            assertTrue(statements <= 2,
                    "Expected <= 2 SQL queries (Show + TicketTypes) without N+1, executed: " + statements);
        } finally {
            statistics.setStatisticsEnabled(prev);
        }
    }

    @Test
    @DisplayName("Venue capacity reduction checks active+inactive ticket allocations across multiple shows and ignores cancelled shows")
    void testVenueCapacityReductionCrossShowAndInactiveCheck() throws Exception {
        User owner = createUser("Venue Cap Org", "p5_vcap", "ORGANIZER");
        User admin = createUser("Venue Cap Admin", "p5_vadm", "ADMIN");
        Category cat = createCategory("P5VCapCat");
        Venue venue = createVenue(owner, "Multi-Show Hall", 750);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(owner, cat, "Multi-Show Event", Event.EventStatus.PUBLISHED);
        Show show1 = createShow(event, venue, now.plus(12, ChronoUnit.DAYS), now.plus(12, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);
        Show show2 = createShow(event, venue, now.plus(13, ChronoUnit.DAYS), now.plus(13, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);
        Show cancelledShow = createShow(event, venue, now.plus(14, ChronoUnit.DAYS), now.plus(14, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.CANCELLED);

        // Show 1: Active 200 + Inactive 350 = 550 total
        ShowTicketType s1Active = new ShowTicketType(show1, "S1 Active", null, new BigDecimal("100.00"), 200);
        s1Active.setActive(true);
        createdTicketTypeIds.add(ticketTypeRepository.saveAndFlush(s1Active).getTicketTypeId());

        ShowTicketType s1Inactive = new ShowTicketType(show1, "S1 Inactive", null, new BigDecimal("150.00"), 350);
        s1Inactive.setActive(false);
        createdTicketTypeIds.add(ticketTypeRepository.saveAndFlush(s1Inactive).getTicketTypeId());

        // Show 2: Active 300
        ShowTicketType s2Active = new ShowTicketType(show2, "S2 Active", null, new BigDecimal("100.00"), 300);
        createdTicketTypeIds.add(ticketTypeRepository.saveAndFlush(s2Active).getTicketTypeId());

        // Cancelled Show 3: 700 allocated prior to cancellation (must NOT block reduction)
        ShowTicketType s3Cancelled = new ShowTicketType(cancelledShow, "S3 Cancelled", null, new BigDecimal("100.00"), 700);
        createdTicketTypeIds.add(ticketTypeRepository.saveAndFlush(s3Cancelled).getTicketTypeId());

        // Attempt to reduce venue capacity to 500 -> rejected 409 because Show 1 has 550 (200 active + 350 inactive)
        mockMvc.perform(put("/api/v1/venues/" + venue.getVenueId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"venueName\":\"Multi-Show Hall\",\"addressLine\":\"10 Main St\",\"city\":\"Nagpur\",\"state\":\"MH\",\"country\":\"India\",\"postalCode\":\"440001\",\"capacity\":500}"))
                .andExpect(status().isConflict());

        // Reduce to 550 succeeds (exact match for max show allocation 550; cancelled show's 700 ignored)
        mockMvc.perform(put("/api/v1/venues/" + venue.getVenueId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"venueName\":\"Multi-Show Hall\",\"addressLine\":\"10 Main St\",\"city\":\"Nagpur\",\"state\":\"MH\",\"country\":\"India\",\"postalCode\":\"440001\",\"capacity\":550}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacity").value(550));

        // Admin increasing capacity back to 800 succeeds and existing metadata updates work
        mockMvc.perform(put("/api/v1/venues/" + venue.getVenueId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"venueName\":\"Multi-Show Grand Hall\",\"addressLine\":\"10 Main St\",\"city\":\"Nagpur\",\"state\":\"MH\",\"country\":\"India\",\"postalCode\":\"440001\",\"capacity\":800}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venueName").value("Multi-Show Grand Hall"))
                .andExpect(jsonPath("$.capacity").value(800));
    }

    @Test
    @DisplayName("Concurrent venue capacity reduction and ticket allocation serialize safely without deadlock or invariant violation")
    void testConcurrentVenueReductionAndTicketAllocationConsistency() throws Exception {
        User owner = createUser("Race Org", "p5_race", "ORGANIZER");
        Category cat = createCategory("P5RaceCat");
        Venue venue = createVenue(owner, "Race Hall", 750);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event event = createEvent(owner, cat, "Race Event", Event.EventStatus.PUBLISHED);
        Show show = createShow(event, venue, now.plus(15, ChronoUnit.DAYS), now.plus(15, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);

        String ownerToken = bearer(owner, "ORGANIZER");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Future<Integer> venueUpdateFuture = executor.submit(() -> {
            ready.countDown();
            start.await();
            MvcResult res = mockMvc.perform(put("/api/v1/venues/" + venue.getVenueId())
                            .header(HttpHeaders.AUTHORIZATION, ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"venueName\":\"Race Hall\",\"addressLine\":\"10 Main St\",\"city\":\"Nagpur\",\"state\":\"MH\",\"country\":\"India\",\"postalCode\":\"440001\",\"capacity\":400}"))
                    .andReturn();
            return res.getResponse().getStatus();
        });

        Future<Integer> ticketCreateFuture = executor.submit(() -> {
            ready.countDown();
            start.await();
            MvcResult res = mockMvc.perform(post("/api/v1/shows/" + show.getShowId() + "/ticket-types")
                            .header(HttpHeaders.AUTHORIZATION, ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"ticketName\":\"Race Tier\",\"price\":250.00,\"totalQuantity\":500}"))
                    .andReturn();
            int code = res.getResponse().getStatus();
            if (code == 201) {
                JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
                createdTicketTypeIds.add(json.get("ticketTypeId").asLong());
            }
            return code;
        });

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();

        int venueStatus = venueUpdateFuture.get(30, TimeUnit.SECONDS);
        int ticketStatus = ticketCreateFuture.get(30, TimeUnit.SECONDS);
        executor.shutdown();

        Venue finalVenue = venueRepository.findById(venue.getVenueId()).orElseThrow();
        long finalAllocated = ticketTypeRepository.sumTotalQuantityByShowId(show.getShowId());

        // Strictly mutually exclusive: never can both succeed!
        boolean venueReducedThenAllocationRejected = (venueStatus == 200 && ticketStatus == 409
                && finalVenue.getCapacity() == 400 && finalAllocated == 0L);
        boolean allocationCommittedThenVenueRejected = (venueStatus == 409 && ticketStatus == 201
                && finalVenue.getCapacity() == 750 && finalAllocated == 500L);

        assertTrue(venueReducedThenAllocationRejected || allocationCommittedThenVenueRejected,
                "Expected serialized mutual exclusion without deadlock, got venueStatus=" + venueStatus
                        + ", ticketStatus=" + ticketStatus
                        + ", finalCapacity=" + finalVenue.getCapacity()
                        + ", finalAllocated=" + finalAllocated);
        assertTrue(finalAllocated <= finalVenue.getCapacity());
    }
}
