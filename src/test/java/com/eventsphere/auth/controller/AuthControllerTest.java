package com.eventsphere.auth.controller;

import com.eventsphere.auth.dto.RegisterRequest;
import com.eventsphere.auth.security.LoginRateLimiter;
import com.eventsphere.auth.service.AuthService;
import com.eventsphere.auth.service.RefreshTokenService;
import com.eventsphere.common.exception.GlobalExceptionHandler;
import com.eventsphere.common.exception.UserAlreadyExistsException;
import com.eventsphere.user.dto.UserProfileResponse;
import com.eventsphere.user.service.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private UserService userService;

    @MockBean
    private AuthService authService;

    @MockBean
    private RefreshTokenService refreshTokenService;

    @MockBean
    private LoginRateLimiter loginRateLimiter;

    @MockBean
    private CsrfTokenRepository csrfTokenRepository;

    @Test
    @DisplayName("POST /api/v1/auth/register with valid payload returns 201 Created and profile response")
    void register_validPayload_returns201Created() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "Alice Smith",
                "alice.smith@example.com",
                "SecurePassword123!",
                "+19876543210"
        );

        UserProfileResponse response = new UserProfileResponse(
                1L,
                "Alice Smith",
                "alice.smith@example.com",
                "+19876543210",
                false,
                Instant.parse("2026-11-26T12:00:00Z"),
                Set.of("CUSTOMER")
        );

        when(userService.register(any(RegisterRequest.class))).thenReturn(response);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(1))
                .andExpect(jsonPath("$.fullName").value("Alice Smith"))
                .andExpect(jsonPath("$.email").value("alice.smith@example.com"))
                .andExpect(jsonPath("$.phone").value("+19876543210"))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.rawPassword").doesNotExist());

        ArgumentCaptor<RegisterRequest> captor = ArgumentCaptor.forClass(RegisterRequest.class);
        verify(userService).register(captor.capture());
        assertEquals("Alice Smith", captor.getValue().getFullName());
        assertEquals("alice.smith@example.com", captor.getValue().getEmail());
        assertEquals("SecurePassword123!", captor.getValue().getPassword());
        assertEquals("+19876543210", captor.getValue().getPhone());
    }

    @Test
    @DisplayName("POST /api/v1/auth/register with duplicate email returns 409 Conflict")
    void register_duplicateEmail_returns409Conflict() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "Alice Smith",
                "alice.smith@example.com",
                "SecurePassword123!",
                null
        );

        when(userService.register(any(RegisterRequest.class)))
                .thenThrow(new UserAlreadyExistsException("Email is already registered"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Email is already registered"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    @DisplayName("POST /api/v1/auth/register with blank full name returns 400 Bad Request")
    void register_blankFullName_returns400BadRequest() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "",
                "valid.email@example.com",
                "ValidPassword123!",
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.validationErrors.fullName").exists());

        verify(userService, never()).register(any());
    }

    @Test
    @DisplayName("POST /api/v1/auth/register with invalid email format returns 400 Bad Request")
    void register_invalidEmail_returns400BadRequest() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "Valid Name",
                "invalid-email-format",
                "ValidPassword123!",
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.validationErrors.email").exists());

        verify(userService, never()).register(any());
    }

    @Test
    @DisplayName("POST /api/v1/auth/register with short password returns 400 Bad Request")
    void register_shortPassword_returns400BadRequest() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "Valid Name",
                "valid.email@example.com",
                "short",
                null
        );

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.validationErrors.password").exists());

        verify(userService, never()).register(any());
    }

    @Test
    @DisplayName("POST /api/v1/auth/register response never exposes sensitive password fields")
    void register_responseDoesNotExposeSensitiveFields() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "Bob Jones",
                "bob.jones@example.com",
                "VerySecretPassword999!",
                null
        );

        UserProfileResponse response = new UserProfileResponse(
                2L,
                "Bob Jones",
                "bob.jones@example.com",
                null,
                false,
                Instant.now(),
                Set.of("CUSTOMER")
        );

        when(userService.register(any(RegisterRequest.class))).thenReturn(response);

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
