package com.eventsphere.booking.controller;

import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.auth.security.CustomUserDetailsService;
import com.eventsphere.auth.security.JwtService;
import com.eventsphere.auth.security.RestAccessDeniedHandler;
import com.eventsphere.auth.security.RestAuthenticationEntryPoint;
import com.eventsphere.auth.security.SecurityConfig;
import com.eventsphere.booking.dto.BookingItemResponse;
import com.eventsphere.booking.dto.BookingResponse;
import com.eventsphere.booking.dto.BookingSummaryResponse;
import com.eventsphere.booking.dto.CreateBookingRequest;
import com.eventsphere.booking.service.BookingService;
import com.eventsphere.common.exception.GlobalExceptionHandler;
import com.eventsphere.common.response.PagedResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = BookingController.class)
@Import({
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
class BookingControllerWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BookingService bookingService;

    @MockBean
    private JwtService jwtService;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    private Authentication customerAuth(Long userId, String... roles) {
        List<SimpleGrantedAuthority> authorities = java.util.Arrays.stream(roles)
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                .toList();
        CustomUserDetails principal = new CustomUserDetails(
                userId, "Test Customer", "cust@example.com", "hash", true, authorities);
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    @Test
    @DisplayName("Anonymous booking requests return 401 Unauthorized across all booking endpoints")
    void anonymousRequests_return401() throws Exception {
        mockMvc.perform(post("/api/v1/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":71,\"items\":[{\"ticketTypeId\":33,\"quantity\":1}]}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/bookings"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/bookings/1"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/bookings/reference/BK-ABC"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/bookings/1/cancel"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Invalid CreateBookingRequest payloads return 400 Bad Request with field validationErrors")
    void createBooking_invalidPayload_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/bookings")
                        .with(authentication(customerAuth(5L, "CUSTOMER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":null,\"items\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.showId").exists())
                .andExpect(jsonPath("$.validationErrors.items").exists());

        mockMvc.perform(post("/api/v1/bookings")
                        .with(authentication(customerAuth(5L, "CUSTOMER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showId\":71,\"items\":[{\"ticketTypeId\":null,\"quantity\":0}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("Authenticated customer and organizer-with-customer create bookings cleanly without CSRF token")
    void createBooking_authenticatedCustomer_returns201() throws Exception {
        BookingResponse resp = new BookingResponse(
                100L, "BK-12345", 5L, 71L, 62L, "Summit",
                19L, "Hall", "Nagpur", Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200),
                "HELD", new BigDecimal("1098.00"), new BigDecimal("1098.00"), "INR",
                Instant.now().plusSeconds(900), null, Instant.now(), Instant.now(),
                List.of(new BookingItemResponse(1L, 33L, "GA", 2, new BigDecimal("549.00"), new BigDecimal("1098.00")))
        );

        when(bookingService.createBooking(any(CreateBookingRequest.class), eq(5L))).thenReturn(resp);

        mockMvc.perform(post("/api/v1/bookings")
                        .with(authentication(customerAuth(5L, "CUSTOMER", "ORGANIZER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                objectMapper.readTree("{\"showId\":71,\"items\":[{\"ticketTypeId\":33,\"quantity\":2}]}"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingId").value(100))
                .andExpect(jsonPath("$.bookingReference").value("BK-12345"))
                .andExpect(jsonPath("$.status").value("HELD"))
                .andExpect(jsonPath("$.totalAmount").value(1098.00));
    }

    @Test
    @DisplayName("Booking retrieval and cancellation endpoints return expected 200 OK payloads")
    void retrievalAndCancel_return200() throws Exception {
        BookingResponse resp = new BookingResponse(
                100L, "BK-12345", 5L, 71L, 62L, "Summit",
                19L, "Hall", "Nagpur", Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200),
                "HELD", new BigDecimal("549.00"), new BigDecimal("549.00"), "INR",
                Instant.now().plusSeconds(900), null, Instant.now(), Instant.now(), List.of()
        );
        BookingSummaryResponse summary = new BookingSummaryResponse(
                100L, "BK-12345", 71L, 62L, "Summit", "Hall", "Nagpur",
                Instant.now().plusSeconds(3600), "HELD", 1, new BigDecimal("549.00"), "INR",
                Instant.now().plusSeconds(900), null, Instant.now()
        );

        when(bookingService.getMyBookings(eq(5L), any(), eq(0), eq(12)))
                .thenReturn(new PagedResponse<>(List.of(summary), 0, 12, 1, 1, true, true));
        when(bookingService.getBookingById(100L, 5L, false)).thenReturn(resp);
        when(bookingService.getBookingByReference("BK-12345", 5L, false)).thenReturn(resp);
        when(bookingService.cancelBooking(100L, 5L, false)).thenReturn(new BookingResponse(
                100L, "BK-12345", 5L, 71L, 62L, "Summit",
                19L, "Hall", "Nagpur", resp.showStartsAt(), resp.showEndsAt(),
                "CANCELLED", new BigDecimal("549.00"), new BigDecimal("549.00"), "INR",
                resp.expiresAt(), null, resp.createdAt(), resp.updatedAt(), List.of()
        ));

        mockMvc.perform(get("/api/v1/bookings").with(authentication(customerAuth(5L, "CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].bookingReference").value("BK-12345"));

        mockMvc.perform(get("/api/v1/bookings/100").with(authentication(customerAuth(5L, "CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId").value(100));

        mockMvc.perform(get("/api/v1/bookings/reference/BK-12345").with(authentication(customerAuth(5L, "CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingReference").value("BK-12345"));

        mockMvc.perform(post("/api/v1/bookings/100/cancel").with(authentication(customerAuth(5L, "CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}
