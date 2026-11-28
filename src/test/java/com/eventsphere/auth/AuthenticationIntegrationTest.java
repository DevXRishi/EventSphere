package com.eventsphere.auth;

import com.eventsphere.auth.dto.LoginRequest;
import com.eventsphere.auth.entity.RefreshToken;
import com.eventsphere.auth.repository.RefreshTokenRepository;
import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.auth.security.LoginRateLimiter;
import com.eventsphere.user.entity.Role;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.entity.UserRole;
import com.eventsphere.user.repository.RoleRepository;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.user.repository.UserRoleRepository;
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
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthenticationIntegrationTest {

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginRateLimiter loginRateLimiter;

    private final Set<String> testEmailsToClean = new HashSet<>();

    @AfterEach
    void tearDown() {
        loginRateLimiter.resetAll();
        for (String email : testEmailsToClean) {
            Optional<User> userOpt = userRepository.findByEmail(email);
            if (userOpt.isPresent()) {
                User user = userOpt.get();
                List<RefreshToken> tokens = refreshTokenRepository.findByUser_UserId(user.getUserId());
                for (RefreshToken t : tokens) {
                    t.setReplacedBy(null);
                }
                refreshTokenRepository.saveAll(tokens);
                refreshTokenRepository.deleteAll(tokens);

                List<UserRole> roles = userRoleRepository.findByUser_UserId(user.getUserId());
                userRoleRepository.deleteAll(roles);
                userRepository.delete(user);
            }
        }
        testEmailsToClean.clear();
    }

    private String generateUniqueEmail() {
        String email = "auth_test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "@eventsphere-test.com";
        testEmailsToClean.add(email);
        return email;
    }

    private User createVerifiedCustomer(String email, String rawPassword, boolean enabled) {
        testEmailsToClean.add(email);
        Role role = roleRepository.findByRoleName("CUSTOMER")
                .or(() -> roleRepository.findByRoleName("ROLE_CUSTOMER"))
                .orElseThrow();

        User user = new User("Auth Test User", email, passwordEncoder.encode(rawPassword), "+12025550180");
        user.setEnabled(enabled);
        User savedUser = userRepository.save(user);

        UserRole userRole = new UserRole(savedUser, role);
        userRoleRepository.save(userRole);

        return savedUser;
    }

    @Test
    @DisplayName("Login with valid credentials returns access token, profile, and sets HttpOnly refresh cookie")
    void login_validCredentials_returnsAccessTokenAndSetsCookie() throws Exception {
        String email = generateUniqueEmail();
        String password = "CorrectPassword123!";
        User user = createVerifiedCustomer(email, password, true);

        LoginRequest request = new LoginRequest(email, password);

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").isNumber())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        List<String> cookieHeaders = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertFalse(cookieHeaders.isEmpty(), "Set-Cookie headers must be present");
        String refreshCookieHeader = cookieHeaders.stream()
                .filter(c -> c.contains("eventsphere_refresh_token="))
                .findFirst()
                .orElse(null);
        assertNotNull(refreshCookieHeader, "Refresh token must be issued via Set-Cookie header");
        assertTrue(refreshCookieHeader.contains("HttpOnly"));
        assertTrue(refreshCookieHeader.contains("Path=/api/v1/auth"));

        boolean hasCsrfCookie = cookieHeaders.stream().anyMatch(c -> c.contains("XSRF-TOKEN="));
        assertTrue(hasCsrfCookie, "XSRF-TOKEN cookie must be issued on login for CSRF defense");

        List<RefreshToken> tokens = refreshTokenRepository.findByUser_UserId(user.getUserId());
        assertFalse(tokens.isEmpty(), "Refresh token must be stored in PostgreSQL");
        assertEquals(64, tokens.get(0).getTokenHash().length(), "Token hash must be SHA-256");
    }

    @Test
    @DisplayName("Login with incorrect password returns generic 401 error")
    void login_incorrectPassword_returns401() throws Exception {
        String email = generateUniqueEmail();
        createVerifiedCustomer(email, "CorrectPassword123!", true);

        LoginRequest request = new LoginRequest(email, "WrongPassword999!");

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    @DisplayName("Login with disabled account returns 401 Unauthorized")
    void login_disabledAccount_returns401() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        createVerifiedCustomer(email, password, false);

        LoginRequest request = new LoginRequest(email, password);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Account is disabled"));
    }

    @Test
    @DisplayName("Login with non-existent email returns generic 401 error without revealing existence")
    void login_nonExistentUser_returnsGeneric401() throws Exception {
        LoginRequest request = new LoginRequest("nonexistent_user@example.com", "Password123!");

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    @DisplayName("Repeated failed login attempts trigger rate limiting with 429 and Retry-After header")
    void login_rateLimiting_blocksExcessiveFailures() throws Exception {
        String email = generateUniqueEmail();
        createVerifiedCustomer(email, "ValidPassword123!", true);
        LoginRequest badRequest = new LoginRequest(email, "WrongPassword!");

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(badRequest)))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badRequest)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    @DisplayName("Refresh token rotation issues new access token, rotates cookie, and marks old token revoked")
    void refresh_validCookie_rotatesTokenSuccessfully() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        User user = createVerifiedCustomer(email, password, true);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCookie = loginResult.getResponse().getCookie("eventsphere_refresh_token");
        assertNotNull(loginCookie);

        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(csrf())
                        .cookie(loginCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andReturn();

        Cookie rotatedCookie = refreshResult.getResponse().getCookie("eventsphere_refresh_token");
        assertNotNull(rotatedCookie);
        assertTrue(!loginCookie.getValue().equals(rotatedCookie.getValue()), "Rotated cookie must carry a new token");

        List<RefreshToken> tokens = refreshTokenRepository.findByUser_UserId(user.getUserId());
        assertEquals(2, tokens.size(), "Database must track both original and rotated tokens");

        long revokedCount = tokens.stream().filter(t -> t.getRevokedAt() != null).count();
        assertEquals(1, revokedCount, "Original token must be marked as revoked");
    }

    @Test
    @DisplayName("POST /api/v1/auth/refresh without CSRF token returns 403 Forbidden")
    void refresh_withoutCsrfToken_returns403Forbidden() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        createVerifiedCustomer(email, password, true);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCookie = loginResult.getResponse().getCookie("eventsphere_refresh_token");
        assertNotNull(loginCookie);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(loginCookie))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Reusing a revoked refresh token triggers compromise detection and revokes family")
    void refresh_revokedTokenReuse_triggersFamilyRevocation() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        User user = createVerifiedCustomer(email, password, true);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();

        Cookie originalCookie = loginResult.getResponse().getCookie("eventsphere_refresh_token");

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(csrf())
                        .cookie(originalCookie))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(csrf())
                        .cookie(originalCookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Refresh token has already been revoked. Potential token reuse detected."));

        List<RefreshToken> tokens = refreshTokenRepository.findByUser_UserId(user.getUserId());
        for (RefreshToken t : tokens) {
            assertNotNull(t.getRevokedAt(), "All tokens in family must be revoked after reuse detection");
        }
    }

    @Test
    @DisplayName("Simultaneous concurrent refresh requests cannot create multiple valid descendants")
    void refresh_concurrentRequests_preventsMultipleValidDescendants() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        User user = createVerifiedCustomer(email, password, true);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();

        Cookie originalCookie = loginResult.getResponse().getCookie("eventsphere_refresh_token");
        assertNotNull(originalCookie);

        int concurrency = 2;
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        CountDownLatch readyLatch = new CountDownLatch(concurrency);
        CountDownLatch startLatch = new CountDownLatch(1);

        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < concurrency; i++) {
            futures.add(executor.submit(() -> {
                readyLatch.countDown();
                startLatch.await();
                MvcResult res = mockMvc.perform(post("/api/v1/auth/refresh")
                                .with(csrf())
                                .cookie(originalCookie))
                        .andReturn();
                return res.getResponse().getStatus();
            }));
        }

        readyLatch.await(5, TimeUnit.SECONDS);
        startLatch.countDown();

        AtomicInteger okCount = new AtomicInteger(0);
        AtomicInteger unauthorizedCount = new AtomicInteger(0);

        for (Future<Integer> f : futures) {
            int status = f.get(10, TimeUnit.SECONDS);
            if (status == 200) {
                okCount.incrementAndGet();
            } else if (status == 401) {
                unauthorizedCount.incrementAndGet();
            }
        }
        executor.shutdown();

        assertTrue(okCount.get() <= 1, "At most one concurrent request can successfully rotate the token");

        List<RefreshToken> tokens = refreshTokenRepository.findByUser_UserId(user.getUserId());
        long activeDescendants = tokens.stream().filter(t -> t.getRevokedAt() == null).count();
        assertTrue(activeDescendants <= 1, "Concurrent race must not spawn multiple active descendant tokens");
    }

    @Test
    @DisplayName("Logout revokes active refresh token and clears cookie")
    void logout_activeSession_revokesTokenAndClearsCookie() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        User user = createVerifiedCustomer(email, password, true);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCookie = loginResult.getResponse().getCookie("eventsphere_refresh_token");

        MvcResult logoutResult = mockMvc.perform(post("/api/v1/auth/logout")
                        .with(csrf())
                        .cookie(loginCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Logged out successfully"))
                .andReturn();

        Cookie clearedCookie = logoutResult.getResponse().getCookie("eventsphere_refresh_token");
        assertNotNull(clearedCookie);
        assertEquals(0, clearedCookie.getMaxAge(), "Cookie must be expired on logout");

        List<RefreshToken> tokens = refreshTokenRepository.findByUser_UserId(user.getUserId());
        assertEquals(1, tokens.size());
        assertNotNull(tokens.get(0).getRevokedAt(), "Token in PostgreSQL must be marked as revoked");
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout without CSRF token returns 403 Forbidden")
    void logout_withoutCsrfToken_returns403Forbidden() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        createVerifiedCustomer(email, password, true);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCookie = loginResult.getResponse().getCookie("eventsphere_refresh_token");

        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(loginCookie))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("CORS preflight for configured allowed origin returns expected headers with credentials")
    void cors_preflightAllowedOrigin_returnsCorsHeaders() throws Exception {
        mockMvc.perform(options("/api/v1/auth/login")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    @DisplayName("CORS preflight for untrusted origin does not return Access-Control-Allow-Origin")
    void cors_preflightUntrustedOrigin_doesNotAllow() throws Exception {
        mockMvc.perform(options("/api/v1/auth/login")
                        .header("Origin", "http://untrusted-attacker.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    @DisplayName("GET /api/v1/users/me with valid Bearer token returns authenticated user profile")
    void usersMe_validToken_returnsProfile() throws Exception {
        String email = generateUniqueEmail();
        String password = "Password123!";
        createVerifiedCustomer(email, password, true);

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode jsonNode = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String accessToken = jsonNode.get("accessToken").asText();

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.fullName").value("Auth Test User"))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    @DisplayName("GET /api/v1/users/me without Bearer token returns 401 Unauthorized")
    void usersMe_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    @DisplayName("GET /api/v1/users/me with invalid or tampered Bearer token returns 401 Unauthorized")
    void usersMe_tamperedToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tampered.invalid.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    @DisplayName("CustomUserDetails maps entity roles to ROLE_ prefixed Spring Security authorities")
    void customUserDetails_mapsRolesToSpringAuthorities() {
        User user = new User("Jane Doe", "jane@example.com", "hash", null);
        Role roleOrganizer = new Role("ORGANIZER", "Organizer role");
        Role roleAdmin = new Role("ADMIN", "Admin role");

        UserRole ur1 = new UserRole(user, roleOrganizer);
        UserRole ur2 = new UserRole(user, roleAdmin);

        CustomUserDetails userDetails = CustomUserDetails.fromUser(user, List.of(ur1, ur2));

        Set<String> authorities = userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(java.util.stream.Collectors.toSet());

        assertTrue(authorities.contains("ROLE_ORGANIZER"), "Must map ORGANIZER to ROLE_ORGANIZER");
        assertTrue(authorities.contains("ROLE_ADMIN"), "Must map ADMIN to ROLE_ADMIN");
        assertEquals(2, authorities.size());
    }
}
