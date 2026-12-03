package com.eventsphere;

import com.eventsphere.auth.dto.LoginRequest;
import com.eventsphere.auth.entity.RefreshToken;
import com.eventsphere.auth.repository.RefreshTokenRepository;
import com.eventsphere.auth.security.JwtService;
import com.eventsphere.auth.security.LoginRateLimiter;
import com.eventsphere.event.dto.CreateCategoryRequest;
import com.eventsphere.event.dto.CreateEventRequest;
import com.eventsphere.event.dto.UpdateEventRequest;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.CategoryRepository;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.show.dto.CreateShowRequest;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import com.eventsphere.user.entity.Role;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.entity.UserRole;
import com.eventsphere.user.repository.RoleRepository;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.user.repository.UserRoleRepository;
import com.eventsphere.venue.dto.CreateVenueRequest;
import com.eventsphere.venue.dto.UpdateVenueRequest;
import com.eventsphere.venue.entity.Venue;
import com.eventsphere.venue.repository.VenueRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Phase3IntegrationTest {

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
    private RefreshTokenRepository refreshTokenRepository;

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
    private LoginRateLimiter loginRateLimiter;

    private final Set<Long> createdUserIds = new LinkedHashSet<>();
    private final Set<Long> createdCategoryIds = new LinkedHashSet<>();
    private final Set<Long> createdVenueIds = new LinkedHashSet<>();
    private final Set<Long> createdEventIds = new LinkedHashSet<>();
    private final Set<Long> createdShowIds = new LinkedHashSet<>();

    @AfterEach
    void tearDown() {
        loginRateLimiter.resetAll();

        // Gather any child records linked to tracked events/venues/users even if a test failed mid-flight
        for (Long userId : createdUserIds) {
            for (Event e : eventRepository.findByOrganizer_UserId(userId)) {
                createdEventIds.add(e.getEventId());
            }
            for (Venue v : venueRepository.findByCreatedBy_UserId(userId)) {
                createdVenueIds.add(v.getVenueId());
            }
        }

        for (Long eventId : createdEventIds) {
            for (Show s : showRepository.findByEvent_EventId(eventId)) {
                createdShowIds.add(s.getShowId());
            }
        }
        for (Long venueId : createdVenueIds) {
            for (Show s : showRepository.findByVenue_VenueId(venueId)) {
                createdShowIds.add(s.getShowId());
            }
        }

        // Delete strictly tracked records in FK dependency order: shows -> events -> venues -> categories -> tokens/roles/users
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

        for (Long catId : createdCategoryIds) {
            if (categoryRepository.existsById(catId)) {
                categoryRepository.deleteById(catId);
            }
        }
        createdCategoryIds.clear();

        for (Long userId : createdUserIds) {
            List<RefreshToken> tokens = refreshTokenRepository.findByUser_UserId(userId);
            if (!tokens.isEmpty()) {
                for (RefreshToken t : tokens) {
                    t.setReplacedBy(null);
                }
                refreshTokenRepository.saveAll(tokens);
                refreshTokenRepository.deleteAll(tokens);
            }
            List<UserRole> userRoles = userRoleRepository.findByUser_UserId(userId);
            if (!userRoles.isEmpty()) {
                userRoleRepository.deleteAll(userRoles);
            }
            if (userRepository.existsById(userId)) {
                userRepository.deleteById(userId);
            }
        }
        createdUserIds.clear();
    }

    private User createTestUser(String fullName, String emailPrefix, String roleName) {
        String email = emailPrefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "@eventsphere-test.com";
        User user = new User(fullName, email, passwordEncoder.encode("Password123!"), "+1234567890");
        User savedUser = userRepository.save(user);
        createdUserIds.add(savedUser.getUserId());

        Role role = roleRepository.findByRoleName(roleName)
                .or(() -> roleRepository.findByRoleName("ROLE_" + roleName))
                .orElseThrow(() -> new IllegalStateException("Role not found: " + roleName));

        userRoleRepository.save(new UserRole(savedUser, role));
        return savedUser;
    }

    private String getBearerToken(User user, String roleName) {
        return "Bearer " + jwtService.generateAccessToken(user.getUserId(), user.getEmail(), List.of(roleName));
    }

    private Category createTestCategory(String name, boolean active) {
        Category category = new Category(name, "Test category");
        category.setActive(active);
        Category saved = categoryRepository.save(category);
        createdCategoryIds.add(saved.getCategoryId());
        return saved;
    }

    @Test
    @DisplayName("Public category retrieval returns 200 OK without authentication and filters inactive categories")
    void testPublicCategoryRetrieval() throws Exception {
        Category inactive = createTestCategory("Inactive_" + UUID.randomUUID(), false);

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$[*].categoryName", not(hasItem(inactive.getCategoryName()))));
    }

    @Test
    @DisplayName("Category creation requires ADMIN role and returns 409 on duplicates")
    void testCategoryCreationAuthorization() throws Exception {
        User customer = createTestUser("Customer Charlie", "cust_cat", "CUSTOMER");
        String customerToken = getBearerToken(customer, "CUSTOMER");

        CreateCategoryRequest request = new CreateCategoryRequest("E-Sports " + UUID.randomUUID(), "Competitive gaming");

        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());

        User admin = createTestUser("Admin Alice", "admin_cat", "ADMIN");
        String adminToken = getBearerToken(admin, "ADMIN");

        MvcResult result = mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryName").value(request.categoryName()))
                .andReturn();

        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        createdCategoryIds.add(node.get("categoryId").asLong());

        mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Conflict"));
    }

    @Test
    @DisplayName("Self-service organizer activation requires auth, preserves CUSTOMER, handles repeated/concurrent calls, and refreshes JWT roles")
    void testOrganizerOnboardingAndConcurrency() throws Exception {
        mockMvc.perform(post("/api/v1/users/become-organizer"))
                .andExpect(status().isUnauthorized());

        User user = createTestUser("Dan Organizer", "dan_org", "CUSTOMER");

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(user.getEmail(), "Password123!"))))
                .andExpect(status().isOk())
                .andReturn();

        String initialToken = objectMapper.readTree(loginResult.getResponse().getContentAsString()).get("accessToken").asText();
        Cookie refreshCookie = loginResult.getResponse().getCookie("eventsphere_refresh_token");
        assertNotNull(refreshCookie);

        CreateVenueRequest venueRequest = new CreateVenueRequest(
                "Venue X", "Address", "City", "State", "Country", "12345", 500
        );

        mockMvc.perform(post("/api/v1/venues")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + initialToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(venueRequest)))
                .andExpect(status().isForbidden());

        // Concurrent activation calls must both succeed cleanly without HTTP 500 or duplicate role rows
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/users/become-organizer")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + initialToken))
                        .andReturn().getResponse().getStatus();
            }));
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<Integer> future : futures) {
            assertEquals(200, future.get(10, TimeUnit.SECONDS));
        }
        executor.shutdown();

        // Repeated call remains idempotent
        mockMvc.perform(post("/api/v1/users/become-organizer")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + initialToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles", hasItem("CUSTOMER")))
                .andExpect(jsonPath("$.roles", hasItem("ORGANIZER")))
                .andExpect(jsonPath("$.roles", not(hasItem("ADMIN"))));

        assertEquals(2, userRoleRepository.findByUser_UserId(user.getUserId()).size());

        // Refreshing issues an access token with updated roles claim
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(csrf())
                        .cookie(refreshCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.roles", hasItem("ORGANIZER")))
                .andReturn();

        String refreshedToken = objectMapper.readTree(refreshResult.getResponse().getContentAsString()).get("accessToken").asText();
        List<?> tokenRoles = jwtService.extractClaims(refreshedToken).get("roles", List.class);
        assertTrue(tokenRoles.contains("ROLE_ORGANIZER"));

        MvcResult venueRes = mockMvc.perform(post("/api/v1/venues")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(venueRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.venueName").value("Venue X"))
                .andReturn();

        createdVenueIds.add(objectMapper.readTree(venueRes.getResponse().getContentAsString()).get("venueId").asLong());
    }

    @Test
    @DisplayName("Venues listing, city filtering, lookup, 404, ownership, and ADMIN override on system venues")
    void testVenueEndpointsAndAdminOverride() throws Exception {
        User organizer = createTestUser("Org One", "org_venue", "ORGANIZER");
        String orgToken = getBearerToken(organizer, "ORGANIZER");
        User otherOrg = createTestUser("Org Two", "org_venue2", "ORGANIZER");
        String otherOrgToken = getBearerToken(otherOrg, "ORGANIZER");
        User admin = createTestUser("Admin User", "adm_venue", "ADMIN");
        String adminToken = getBearerToken(admin, "ADMIN");

        // Unauthenticated requests
        mockMvc.perform(get("/api/v1/venues")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/venues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        String uniqueCity = "City" + UUID.randomUUID().toString().substring(0, 6);
        CreateVenueRequest req = new CreateVenueRequest("Grand Hall", "1 Main St", uniqueCity, "CA", "USA", "90001", 1200);

        MvcResult createdRes = mockMvc.perform(post("/api/v1/venues")
                        .header(HttpHeaders.AUTHORIZATION, orgToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();

        long venueId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("venueId").asLong();
        createdVenueIds.add(venueId);

        mockMvc.perform(get("/api/v1/venues")
                        .header(HttpHeaders.AUTHORIZATION, otherOrgToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].venueId", hasItem((int) venueId)));

        mockMvc.perform(get("/api/v1/venues")
                        .param("city", uniqueCity.toLowerCase())
                        .header(HttpHeaders.AUTHORIZATION, otherOrgToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].venueName").value("Grand Hall"));

        mockMvc.perform(get("/api/v1/venues/" + venueId)
                        .header(HttpHeaders.AUTHORIZATION, otherOrgToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venueId").value(venueId));

        mockMvc.perform(get("/api/v1/venues/9999999")
                        .header(HttpHeaders.AUTHORIZATION, otherOrgToken))
                .andExpect(status().isNotFound());

        // System-managed venue (createdBy == null)
        Venue systemVenue = venueRepository.save(new Venue("System Arena", "10 Gov Rd", uniqueCity, "CA", "USA", "90002", 5000, null));
        createdVenueIds.add(systemVenue.getVenueId());

        UpdateVenueRequest updateReq = new UpdateVenueRequest("Updated Arena", "10 Gov Rd", uniqueCity, "CA", "USA", "90002", 5500);

        mockMvc.perform(put("/api/v1/venues/" + systemVenue.getVenueId())
                        .header(HttpHeaders.AUTHORIZATION, orgToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/venues/" + systemVenue.getVenueId())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venueName").value("Updated Arena"))
                .andExpect(jsonPath("$.capacity").value(5500));
    }

    @Test
    @DisplayName("Complete Phase 3 workflow: Event updates/slugs, visibility privacy, lifecycle consistency, and overlap detection")
    void testCompletePhase3Workflow() throws Exception {
        User organizerA = createTestUser("Organizer Alpha", "org_alpha", "ORGANIZER");
        String tokenA = getBearerToken(organizerA, "ORGANIZER");

        User organizerB = createTestUser("Organizer Beta", "org_beta", "ORGANIZER");
        String tokenB = getBearerToken(organizerB, "ORGANIZER");

        User customer = createTestUser("Customer Chris", "cust_chris", "CUSTOMER");
        String tokenCustomer = getBearerToken(customer, "CUSTOMER");

        User admin = createTestUser("Admin Alex", "adm_alex", "ADMIN");
        String tokenAdmin = getBearerToken(admin, "ADMIN");

        Category activeCategory = categoryRepository.findByActiveTrue().stream().findFirst().orElseThrow();
        Category inactiveCategory = createTestCategory("Archived_" + UUID.randomUUID(), false);

        CreateVenueRequest venueReq = new CreateVenueRequest(
                "Metropolis Arena", "100 Broadway", "Metropolis", "NY", "USA", "10001", 15000
        );

        MvcResult venueRes = mockMvc.perform(post("/api/v1/venues")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(venueReq)))
                .andExpect(status().isCreated())
                .andReturn();

        long venueId = objectMapper.readTree(venueRes.getResponse().getContentAsString()).get("venueId").asLong();
        createdVenueIds.add(venueId);

        // Inactive category rejected on create
        CreateEventRequest inactiveCatEvent = new CreateEventRequest(inactiveCategory.getCategoryId(), "Invalid Cat Event", "Desc", null);
        mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(inactiveCatEvent)))
                .andExpect(status().isBadRequest());

        String baseTitle = "summer beats " + UUID.randomUUID().toString().substring(0, 6);
        CreateEventRequest eventReq = new CreateEventRequest(
                activeCategory.getCategoryId(),
                baseTitle,
                "Electronic music festival",
                "https://example.com/banner.png"
        );

        MvcResult eventRes = mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(eventReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn();

        JsonNode event1Json = objectMapper.readTree(eventRes.getResponse().getContentAsString());
        long eventId = event1Json.get("eventId").asLong();
        String initialSlug = event1Json.get("slug").asText();
        createdEventIds.add(eventId);

        // Second event with identical title receives -1 slug
        MvcResult event2Res = mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(eventReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value(initialSlug + "-1"))
                .andReturn();
        createdEventIds.add(objectMapper.readTree(event2Res.getResponse().getContentAsString()).get("eventId").asLong());

        // GET /my-events returns only caller's events
        mockMvc.perform(get("/api/v1/events/my-events")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v1/events/my-events")
                        .header(HttpHeaders.AUTHORIZATION, tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Draft update: case-only change preserves slug
        String casedTitle = baseTitle.toUpperCase();
        mockMvc.perform(put("/api/v1/events/" + eventId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateEventRequest(
                                activeCategory.getCategoryId(), casedTitle, "Updated desc", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value(casedTitle))
                .andExpect(jsonPath("$.slug").value(initialSlug));

        // Draft visibility privacy checks
        mockMvc.perform(get("/api/v1/events/" + eventId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/events/" + eventId)
                        .header(HttpHeaders.AUTHORIZATION, tokenCustomer))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/events/" + eventId + "/shows"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/events/9999999/shows"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/events/" + eventId + "/shows")
                        .header(HttpHeaders.AUTHORIZATION, tokenCustomer))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/events/" + eventId)
                        .header(HttpHeaders.AUTHORIZATION, tokenAdmin))
                .andExpect(status().isOk());

        // Publish without shows rejected
        mockMvc.perform(post("/api/v1/events/" + eventId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("at least one scheduled show")));

        Instant startsAt = Instant.now().plusSeconds(86400);
        Instant endsAt = startsAt.plusSeconds(14400);

        // Invalid show window rejected
        mockMvc.perform(post("/api/v1/events/" + eventId + "/shows")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateShowRequest(venueId, endsAt, startsAt))))
                .andExpect(status().isBadRequest());

        // Schedule Show 1
        MvcResult showRes = mockMvc.perform(post("/api/v1/events/" + eventId + "/shows")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateShowRequest(venueId, startsAt, endsAt))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andReturn();
        long showId = objectMapper.readTree(showRes.getResponse().getContentAsString()).get("showId").asLong();
        createdShowIds.add(showId);

        // Overlapping show rejected
        mockMvc.perform(post("/api/v1/events/" + eventId + "/shows")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateShowRequest(venueId, startsAt.plusSeconds(3600), endsAt.plusSeconds(3600)))))
                .andExpect(status().isConflict());

        // Adjacent back-to-back show allowed
        MvcResult adjacentShowRes = mockMvc.perform(post("/api/v1/events/" + eventId + "/shows")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateShowRequest(venueId, endsAt, endsAt.plusSeconds(3600)))))
                .andExpect(status().isCreated())
                .andReturn();
        long adjacentShowId = objectMapper.readTree(adjacentShowRes.getResponse().getContentAsString()).get("showId").asLong();
        createdShowIds.add(adjacentShowId);

        // Publish event
        mockMvc.perform(post("/api/v1/events/" + eventId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // Public access to published event and shows
        mockMvc.perform(get("/api/v1/events/" + eventId)
                        .header(HttpHeaders.AUTHORIZATION, tokenCustomer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value(casedTitle));

        mockMvc.perform(get("/api/v1/events/" + eventId + "/shows"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Cancel one show succeeds (1 remains), cancelling the last scheduled show of PUBLISHED event is rejected (409)
        mockMvc.perform(post("/api/v1/shows/" + adjacentShowId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/shows/" + showId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("last scheduled show")));

        // Published event edit rejected (409)
        mockMvc.perform(put("/api/v1/events/" + eventId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateEventRequest(
                                activeCategory.getCategoryId(), "Blocked Update", "Desc", null))))
                .andExpect(status().isConflict());

        // Non-owner cancel rejected (403)
        mockMvc.perform(post("/api/v1/events/" + eventId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, tokenB))
                .andExpect(status().isForbidden());

        // Cancel event succeeds while leaving show record intact
        mockMvc.perform(post("/api/v1/events/" + eventId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Re-cancelling event rejected (409)
        mockMvc.perform(post("/api/v1/events/" + eventId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isConflict());

        // Scheduling new show on cancelled event rejected (409)
        mockMvc.perform(post("/api/v1/events/" + eventId + "/shows")
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateShowRequest(venueId, startsAt, endsAt))))
                .andExpect(status().isConflict());

        // Cancelled parent event's un-cancelled show must NOT block another event from booking the same venue & time window!
        CreateEventRequest otherEventReq = new CreateEventRequest(activeCategory.getCategoryId(), "Replacement Show " + UUID.randomUUID(), "Desc", null);
        MvcResult otherEventRes = mockMvc.perform(post("/api/v1/events")
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(otherEventReq)))
                .andExpect(status().isCreated())
                .andReturn();
        long otherEventId = objectMapper.readTree(otherEventRes.getResponse().getContentAsString()).get("eventId").asLong();
        createdEventIds.add(otherEventId);

        MvcResult replacementShowRes = mockMvc.perform(post("/api/v1/events/" + otherEventId + "/shows")
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateShowRequest(venueId, startsAt, endsAt))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andReturn();
        createdShowIds.add(objectMapper.readTree(replacementShowRes.getResponse().getContentAsString()).get("showId").asLong());

        // Now cancelling the show of the already-cancelled event succeeds, and repeated cancellation returns 409
        mockMvc.perform(post("/api/v1/shows/" + showId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/shows/" + showId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Cleanup deletes only tracked test records and preserves unrelated database records")
    void testTearDownPreservesUnrelatedRecords() throws Exception {
        Venue unrelatedSentinel = venueRepository.save(
                new Venue("Sentinel Unrelated Venue", "99 Safe Ave", "SafeCity", "NY", "USA", "10099", 250, null));
        try {
            User org = createTestUser("Org Cleanup", "org_cleanup", "ORGANIZER");
            Venue ownedVenue = venueRepository.save(
                    new Venue("Test Tracked Venue", "1 Test St", "TestCity", "NY", "USA", "10001", 100, org));
            createdVenueIds.add(ownedVenue.getVenueId());

            tearDown();

            assertFalse(venueRepository.existsById(ownedVenue.getVenueId()), "Tracked test venue must be removed by tearDown");
            assertTrue(venueRepository.existsById(unrelatedSentinel.getVenueId()), "Unrelated pre-existing venue must be preserved");
        } finally {
            if (venueRepository.existsById(unrelatedSentinel.getVenueId())) {
                venueRepository.deleteById(unrelatedSentinel.getVenueId());
            }
        }
    }
}
