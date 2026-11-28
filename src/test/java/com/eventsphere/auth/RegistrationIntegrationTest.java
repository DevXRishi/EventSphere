package com.eventsphere.auth;

import com.eventsphere.auth.dto.RegisterRequest;
import com.eventsphere.user.entity.Role;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.entity.UserRole;
import com.eventsphere.user.repository.RoleRepository;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.user.repository.UserRoleRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RegistrationIntegrationTest {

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
    private PasswordEncoder passwordEncoder;

    private final Set<String> testEmailsToClean = new HashSet<>();

    @AfterEach
    void tearDown() {
        for (String email : testEmailsToClean) {
            Optional<User> userOptional = userRepository.findByEmail(email);
            if (userOptional.isPresent()) {
                User user = userOptional.get();
                List<UserRole> userRoles = userRoleRepository.findByUser_UserId(user.getUserId());
                userRoleRepository.deleteAll(userRoles);
                userRepository.delete(user);
            }
        }
        testEmailsToClean.clear();
    }

    private String generateUniqueEmail() {
        String uniqueEmail = "test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10) + "@eventsphere-test.com";
        testEmailsToClean.add(uniqueEmail);
        return uniqueEmail;
    }

    @Test
    @DisplayName("Registration flow: HTTP POST -> Controller -> Service -> PostgreSQL persistence with BCrypt and CUSTOMER role")
    void register_successfulFlow_persistsInPostgreSqlWithHashedPasswordAndRole() throws Exception {
        String rawPassword = "ValidTestPassword123!";
        String uniqueEmail = generateUniqueEmail();
        RegisterRequest request = new RegisterRequest(
                "Integration Tester",
                uniqueEmail,
                rawPassword,
                "+12025550199"
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").isNumber())
                .andExpect(jsonPath("$.fullName").value("Integration Tester"))
                .andExpect(jsonPath("$.email").value(uniqueEmail))
                .andExpect(jsonPath("$.phone").value("+12025550199"))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.rawPassword").doesNotExist());

        Optional<User> persistedUserOpt = userRepository.findByEmail(uniqueEmail);
        assertTrue(persistedUserOpt.isPresent(), "User must be persisted in PostgreSQL");

        User persistedUser = persistedUserOpt.get();
        assertEquals("Integration Tester", persistedUser.getFullName());
        assertEquals(uniqueEmail, persistedUser.getEmail());
        assertEquals("+12025550199", persistedUser.getPhone());
        assertTrue(persistedUser.isEnabled(), "New user should be enabled by default");
        assertNotNull(persistedUser.getCreatedAt(), "Creation timestamp must be populated");

        String storedHash = persistedUser.getPasswordHash();
        assertNotNull(storedHash, "Password hash must be stored");
        assertNotEquals(rawPassword, storedHash, "Raw password must NEVER be stored in the database");
        assertTrue(storedHash.startsWith("$2a$") || storedHash.startsWith("$2b$"), "Password must be BCrypt hashed");
        assertTrue(passwordEncoder.matches(rawPassword, storedHash), "Stored BCrypt hash must match original raw password");

        List<UserRole> userRoles = userRoleRepository.findByUser_UserId(persistedUser.getUserId());
        assertFalse(userRoles.isEmpty(), "User must have assigned roles");
        assertEquals(1, userRoles.size(), "User should have exactly 1 default role assigned");
        Long assignedRoleId = userRoles.get(0).getId().getRoleId();
        Role expectedRole = roleRepository.findByRoleName("CUSTOMER")
                .or(() -> roleRepository.findByRoleName("ROLE_CUSTOMER"))
                .orElseThrow(() -> new AssertionError("Expected default CUSTOMER role in database"));
        assertEquals(expectedRole.getRoleId(), assignedRoleId, "Assigned role must match CUSTOMER role in database");
    }

    @Test
    @DisplayName("Duplicate email registration returns 409 Conflict and does not alter database state")
    void register_duplicateEmail_returns409Conflict() throws Exception {
        String rawPassword = "ValidTestPassword123!";
        String uniqueEmail = generateUniqueEmail();
        RegisterRequest initialRequest = new RegisterRequest(
                "Initial User",
                uniqueEmail,
                rawPassword,
                "+12025550198"
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(initialRequest)))
                .andExpect(status().isCreated());

        RegisterRequest duplicateRequest = new RegisterRequest(
                "Duplicate User",
                uniqueEmail.toUpperCase(),
                "AnotherPassword123!",
                "+12025550197"
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicateRequest)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Email is already registered"));

        Optional<User> userOpt = userRepository.findByEmail(uniqueEmail);
        assertTrue(userOpt.isPresent());
        assertEquals("Initial User", userOpt.get().getFullName(), "Original user record should remain unchanged");
    }

    @Test
    @DisplayName("Validation failure returns 400 Bad Request and does not persist user")
    void register_invalidPayload_returns400BadRequestAndDoesNotPersist() throws Exception {
        String invalidEmail = "not-an-email";
        RegisterRequest invalidRequest = new RegisterRequest(
                "",
                invalidEmail,
                "short",
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.validationErrors.fullName").exists())
                .andExpect(jsonPath("$.validationErrors.email").exists())
                .andExpect(jsonPath("$.validationErrors.password").exists());

        assertFalse(userRepository.existsByEmail(invalidEmail), "Invalid registration attempt must not create database record");
    }

    @Test
    @DisplayName("Registration response strictly omits sensitive fields")
    void register_responseSanitization_doesNotExposeSensitiveFields() throws Exception {
        String uniqueEmail = generateUniqueEmail();
        RegisterRequest request = new RegisterRequest(
                "Sanitized User",
                uniqueEmail,
                "ValidSecretPassword123!",
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.rawPassword").doesNotExist())
                .andExpect(jsonPath("$.secret").doesNotExist());
    }
}
