package com.eventsphere;

import com.eventsphere.auth.security.JwtService;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.CategoryRepository;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.show.entity.Show;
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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInRelativeOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Phase4DiscoveryIntegrationTest {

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
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private final Set<Long> createdUserIds = new LinkedHashSet<>();
    private final Set<Long> createdCategoryIds = new LinkedHashSet<>();
    private final Set<Long> createdVenueIds = new LinkedHashSet<>();
    private final Set<Long> createdEventIds = new LinkedHashSet<>();
    private final Set<Long> createdShowIds = new LinkedHashSet<>();

    @AfterEach
    void tearDown() {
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

    private Category createCategory(String prefix, boolean active) {
        Category cat = new Category(prefix + "_" + UUID.randomUUID().toString().substring(0, 8), "Description");
        cat.setActive(active);
        Category saved = categoryRepository.save(cat);
        createdCategoryIds.add(saved.getCategoryId());
        return saved;
    }

    private Venue createVenue(User owner, String name, String city) {
        Venue venue = venueRepository.save(new Venue(name, "10 Main St", city, "State", "Country", "440001", 1000, owner));
        createdVenueIds.add(venue.getVenueId());
        return venue;
    }

    private Event createEvent(User org, Category cat, String title, String desc, Event.EventStatus status, Instant publishedAt) {
        String slug = "p4-" + UUID.randomUUID().toString().substring(0, 12);
        Event event = new Event(org, cat, title, slug, desc, "https://example.com/banner.jpg");
        event.setStatus(status);
        event.setPublishedAt(publishedAt);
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
    @DisplayName("Public discovery filters by published status, keyword (title/description), category, city, date range, upcomingOnly, and same-show guarantee")
    void testDiscoveryFilteringAndSameShowSemantics() throws Exception {
        User organizer = createUser("Org Discovery", "p4_org", "ORGANIZER");
        Category musicCat = createCategory("P4Music", true);
        Category techCat = createCategory("P4Tech", true);
        Category inactiveCat = createCategory("P4Retired", false);

        String tag = "kw" + UUID.randomUUID().toString().substring(0, 6);
        String nagpurCity = "Nagpur" + UUID.randomUUID().toString().substring(0, 5);
        String mumbaiCity = "Mumbai" + UUID.randomUUID().toString().substring(0, 5);

        Venue nagpurVenue = createVenue(organizer, "Nagpur Hall", nagpurCity);
        Venue mumbaiVenue = createVenue(organizer, "Mumbai Arena", mumbaiCity);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant day10 = now.plus(10, ChronoUnit.DAYS);
        Instant day20 = now.plus(20, ChronoUnit.DAYS);
        Instant pastStart = now.minus(3, ChronoUnit.DAYS);

        // Event 1: Published Music, multi-city (Nagpur day10 + Nagpur day15 + Mumbai day20)
        Event multiCityJazz = createEvent(organizer, musicCat, "Alpha Jazz " + tag, "Acoustic evening",
                Event.EventStatus.PUBLISHED, now.minusSeconds(300));
        createShow(multiCityJazz, nagpurVenue, day10, day10.plusSeconds(7200), Show.ShowStatus.SCHEDULED);
        createShow(multiCityJazz, nagpurVenue, day10.plus(5, ChronoUnit.DAYS), day10.plus(5, ChronoUnit.DAYS).plusSeconds(7200), Show.ShowStatus.SCHEDULED);
        createShow(multiCityJazz, mumbaiVenue, day20, day20.plusSeconds(7200), Show.ShowStatus.SCHEDULED);
        createShow(multiCityJazz, mumbaiVenue, day20.plus(2, ChronoUnit.DAYS), day20.plus(2, ChronoUnit.DAYS).plusSeconds(7200), Show.ShowStatus.CANCELLED);

        // Event 2: Published Tech, description-only keyword match, past scheduled show only
        Event pastTech = createEvent(organizer, techCat, "Cloud Conf", "Deep dive " + tag + " architecture",
                Event.EventStatus.PUBLISHED, now.minusSeconds(200));
        createShow(pastTech, nagpurVenue, pastStart, pastStart.plusSeconds(3600), Show.ShowStatus.SCHEDULED);

        // Event 3: Published Music, only cancelled show
        Event cancelledShowEvent = createEvent(organizer, musicCat, "Cancelled Gig " + tag, "Desc",
                Event.EventStatus.PUBLISHED, now.minusSeconds(100));
        createShow(cancelledShowEvent, nagpurVenue, day10, day10.plusSeconds(3600), Show.ShowStatus.CANCELLED);

        // Event 4: Published Music, no shows at all
        Event noShowEvent = createEvent(organizer, musicCat, "No Show " + tag, "Desc",
                Event.EventStatus.PUBLISHED, now.minusSeconds(50));

        // Non-discoverable events: DRAFT, CANCELLED, COMPLETED, and PUBLISHED under inactive category
        createEvent(organizer, musicCat, "Draft " + tag, "Desc", Event.EventStatus.DRAFT, null);
        createEvent(organizer, musicCat, "Cancelled " + tag, "Desc", Event.EventStatus.CANCELLED, now.minusSeconds(40));
        createEvent(organizer, musicCat, "Completed " + tag, "Desc", Event.EventStatus.COMPLETED, now.minusSeconds(400));
        createEvent(organizer, inactiveCat, "InactiveCat " + tag, "Desc", Event.EventStatus.PUBLISHED, now.minusSeconds(20));

        // 1. Keyword (title OR description, case-insensitive) finds only eligible published + active-category events (Events 1, 2, 3, 4)
        mockMvc.perform(get("/api/v1/events").param("q", tag.toUpperCase()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content[*].eventId", hasItem(multiCityJazz.getEventId().intValue())))
                .andExpect(jsonPath("$.content[*].eventId", hasItem(pastTech.getEventId().intValue())))
                .andExpect(jsonPath("$.content[*].eventId", hasItem(cancelledShowEvent.getEventId().intValue())))
                .andExpect(jsonPath("$.content[*].eventId", hasItem(noShowEvent.getEventId().intValue())))
                .andExpect(jsonPath("$.content[0].organizerEmail").doesNotExist())
                .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist());

        // 2. Category + keyword filter
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("categoryId", techCat.getCategoryId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].eventId").value(pastTech.getEventId()));

        // 3. City filter (case-insensitive) excludes cancelled-show-only and no-show events, deduplicates multi-show event
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("city", nagpurCity.toLowerCase()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].eventId", hasItem(multiCityJazz.getEventId().intValue())))
                .andExpect(jsonPath("$.content[*].eventId", hasItem(pastTech.getEventId().intValue())));

        // 4. upcomingOnly=true excludes pastTech (only past scheduled show)
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("city", nagpurCity)
                        .param("upcomingOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].eventId").value(multiCityJazz.getEventId()))
                .andExpect(jsonPath("$.content[0].nextShowAt").value(day10.toString()));

        // 5. Date range boundary: from is inclusive, to is exclusive
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("from", day20.toString())
                        .param("to", day20.plusSeconds(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].eventId").value(multiCityJazz.getEventId()));

        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("from", day20.minusSeconds(3600).toString())
                        .param("to", day20.toString())) // exclusive upper bound!
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // 6. CRITICAL same-show test: multiCityJazz has Nagpur on day10 & Mumbai on day20 -> city=Nagpur + day20 window MUST NOT match!
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("city", nagpurCity)
                        .param("from", day20.minusSeconds(60).toString())
                        .param("to", day20.plusSeconds(60).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // 7. Inactive category filter rejected with 400
        mockMvc.perform(get("/api/v1/events").param("categoryId", inactiveCat.getCategoryId().toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Pagination, sorting, secondary tie-break ordering, and query parameter validation")
    void testPaginationSortingAndValidation() throws Exception {
        User organizer = createUser("Org Sort", "p4_sort", "ORGANIZER");
        Category cat = createCategory("P4SortCat", true);
        String tag = "sort" + UUID.randomUUID().toString().substring(0, 6);

        Instant samePub = Instant.parse("2026-12-01T12:00:00Z");
        Event e1 = createEvent(organizer, cat, "Charlie " + tag, "d", Event.EventStatus.PUBLISHED, samePub);
        Event e2 = createEvent(organizer, cat, "Alpha " + tag, "d", Event.EventStatus.PUBLISHED, samePub);
        Event e3 = createEvent(organizer, cat, "Bravo " + tag, "d", Event.EventStatus.PUBLISHED, samePub.plusSeconds(60));

        // Default sort: publishedAt DESC, then eventId DESC -> e3 first, then e2 (higher ID than e1), then e1
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false))
                .andExpect(jsonPath("$.content[*].eventId", containsInRelativeOrder(e3.getEventId().intValue(), e2.getEventId().intValue())));

        // Second page
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(true))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].eventId").value(e1.getEventId()));

        // Empty page beyond end
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("page", "5")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(3));

        // Title ASC
        mockMvc.perform(get("/api/v1/events")
                        .param("q", tag)
                        .param("sortBy", "title")
                        .param("sortDir", "ASC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].eventId", containsInRelativeOrder(
                        e2.getEventId().intValue(), e3.getEventId().intValue(), e1.getEventId().intValue())));

        // Validation errors -> 400
        mockMvc.perform(get("/api/v1/events").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/events").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/events").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/events").param("sortBy", "invalidField")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/events").param("sortDir", "UP")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/events")
                .param("from", "2026-12-10T10:00:00Z")
                .param("to", "2026-12-10T10:00:00Z")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/events").param("from", "bad-timestamp")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Public event detail by ID & slug, show ordering, and protection of drafts and management routes")
    void testDetailSlugShowsVisibilityAndSecurity() throws Exception {
        User owner = createUser("Owner Org", "p4_owner", "ORGANIZER");
        User customer = createUser("Cust User", "p4_cust", "CUSTOMER");
        User admin = createUser("Admin User", "p4_adm", "ADMIN");
        Category cat = createCategory("P4Vis", true);
        Venue venue = createVenue(owner, "Main Theater", "Nagpur");

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Event published = createEvent(owner, cat, "Public Show Event", "Desc", Event.EventStatus.PUBLISHED, now);
        Show sLate = createShow(published, venue, now.plus(4, ChronoUnit.DAYS), now.plus(4, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);
        Show sEarly = createShow(published, venue, now.plus(2, ChronoUnit.DAYS), now.plus(2, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);
        Show sCancelled = createShow(published, venue, now.plus(3, ChronoUnit.DAYS), now.plus(3, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.CANCELLED);

        Event draft = createEvent(owner, cat, "Secret Draft", "Desc", Event.EventStatus.DRAFT, null);

        // Published by ID & slug: anonymous 200
        mockMvc.perform(get("/api/v1/events/" + published.getEventId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(published.getEventId()))
                .andExpect(jsonPath("$.organizerEmail").doesNotExist());

        mockMvc.perform(get("/api/v1/events/slug/" + published.getSlug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(published.getEventId()));

        // Shows for published: scheduled only, sorted chronologically
        mockMvc.perform(get("/api/v1/events/" + published.getEventId() + "/shows"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].showId").value(sEarly.getShowId()))
                .andExpect(jsonPath("$[1].showId").value(sLate.getShowId()))
                .andExpect(jsonPath("$[*].showId", not(hasItem(sCancelled.getShowId().intValue()))));

        // Anonymous + draft / missing -> 401
        mockMvc.perform(get("/api/v1/events/" + draft.getEventId())).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/events/9999999")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/events/slug/" + draft.getSlug())).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/events/slug/non-existent-slug-xyz")).andExpect(status().isUnauthorized());

        // Customer + draft -> 404
        mockMvc.perform(get("/api/v1/events/" + draft.getEventId()).header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/events/slug/" + draft.getSlug()).header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER")))
                .andExpect(status().isNotFound());

        // Owner & ADMIN + draft -> 200
        mockMvc.perform(get("/api/v1/events/" + draft.getEventId()).header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
        mockMvc.perform(get("/api/v1/events/slug/" + draft.getSlug()).header(HttpHeaders.AUTHORIZATION, bearer(admin, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));

        // Management routes remain protected
        mockMvc.perform(get("/api/v1/events/my-events")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/events/my-events").header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/events/my-events").header(HttpHeaders.AUTHORIZATION, bearer(owner, "ORGANIZER")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer, "CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":" + cat.getCategoryId() + ",\"title\":\"Blocked Event\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Discovery pagination executes constant number of batch queries with no N+1 problem and distinct cities")
    void testBatchQueriesPreventNPlusOne() throws Exception {
        User organizer = createUser("Org Batch", "p4_batch", "ORGANIZER");
        Category cat = createCategory("P4BatchCat", true);
        Venue v1 = createVenue(organizer, "V1", "Pune");
        Venue v2 = createVenue(organizer, "V2", "Nagpur");
        String tag = "batch" + UUID.randomUUID().toString().substring(0, 6);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        for (int i = 0; i < 5; i++) {
            Event e = createEvent(organizer, cat, "Batch Event " + i + " " + tag, "Desc",
                    Event.EventStatus.PUBLISHED, now.minusSeconds(100L * i));
            createShow(e, v1, now.plus(i + 1L, ChronoUnit.DAYS), now.plus(i + 1L, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);
            createShow(e, v2, now.plus(i + 2L, ChronoUnit.DAYS), now.plus(i + 2L, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);
            createShow(e, v2, now.plus(i + 3L, ChronoUnit.DAYS), now.plus(i + 3L, ChronoUnit.DAYS).plusSeconds(3600), Show.ShowStatus.SCHEDULED);
        }

        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        Statistics statistics = sessionFactory.getStatistics();
        boolean previouslyEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        try {
            MvcResult res = mockMvc.perform(get("/api/v1/events")
                            .param("q", tag)
                            .param("size", "5"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(5))
                    .andExpect(jsonPath("$.content.length()").value(5))
                    .andReturn();

            long statementCount = statistics.getPrepareStatementCount();
            assertTrue(statementCount <= 5,
                    "Expected constant batch queries (<=5) for 5 events, but executed " + statementCount);

            JsonNode content = objectMapper.readTree(res.getResponse().getContentAsString()).get("content");
            Set<Long> seenIds = new HashSet<>();
            for (JsonNode item : content) {
                seenIds.add(item.get("eventId").asLong());
                assertEquals(2, item.get("cities").size(), "Distinct cities expected per event");
            }
            assertEquals(5, seenIds.size());
        } finally {
            statistics.setStatisticsEnabled(previouslyEnabled);
        }
    }
}
