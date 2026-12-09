package com.eventsphere.inventory.controller;

import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.auth.security.CustomUserDetailsService;
import com.eventsphere.auth.security.JwtService;
import com.eventsphere.common.exception.GlobalExceptionHandler;
import com.eventsphere.inventory.dto.CreateTicketTypeRequest;
import com.eventsphere.inventory.dto.TicketTypeResponse;
import com.eventsphere.inventory.dto.UpdateTicketTypeRequest;
import com.eventsphere.inventory.dto.UpdateTicketTypeStatusRequest;
import com.eventsphere.inventory.service.TicketTypeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TicketTypeController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class TicketTypeControllerWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private TicketTypeService ticketTypeService;

    @MockBean
    private JwtService jwtService;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    @DisplayName("POST /api/v1/shows/{showId}/ticket-types returns 400 with field errors for invalid fields")
    void createTicketType_invalidPayload_returns400() throws Exception {
        CreateTicketTypeRequest invalid = new CreateTicketTypeRequest(
                "   ",
                "desc",
                new BigDecimal("-5.123"),
                -1,
                null,
                null
        );

        mockMvc.perform(post("/api/v1/shows/71/ticket-types")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.ticketName").exists())
                .andExpect(jsonPath("$.validationErrors.price").exists())
                .andExpect(jsonPath("$.validationErrors.totalQuantity").exists());
    }

    @Test
    @DisplayName("PUT /api/v1/shows/{showId}/ticket-types/{ticketTypeId} returns 400 for missing/too-long name and >2 decimal places")
    void updateTicketType_invalidPayload_returns400() throws Exception {
        String over100 = "A".repeat(101);
        UpdateTicketTypeRequest invalid = new UpdateTicketTypeRequest(
                over100,
                null,
                new BigDecimal("199.999"),
                null,
                null,
                null
        );

        mockMvc.perform(put("/api/v1/shows/71/ticket-types/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.ticketName").exists())
                .andExpect(jsonPath("$.validationErrors.price").exists())
                .andExpect(jsonPath("$.validationErrors.totalQuantity").exists());
    }

    @Test
    @DisplayName("PATCH /api/v1/shows/{showId}/ticket-types/{ticketTypeId}/status returns 400 when active is null and accepts isActive alias")
    void updateTicketTypeStatus_validationAndAlias() throws Exception {
        mockMvc.perform(patch("/api/v1/shows/71/ticket-types/5/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.active").exists());

        CustomUserDetails organizer = new CustomUserDetails(
                10L, "Org", "org@example.com", "hash", true,
                List.of(new SimpleGrantedAuthority("ROLE_ORGANIZER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(organizer, null, organizer.getAuthorities()));

        try {
            TicketTypeResponse resp = new TicketTypeResponse(
                    5L, 71L, "VIP", "Desc", new BigDecimal("500.00"),
                    100, 10, 20, 70, null, null, false, Instant.now(), Instant.now());

            when(ticketTypeService.updateTicketTypeStatus(eq(71L), eq(5L), any(UpdateTicketTypeStatusRequest.class), eq(10L), eq(false)))
                    .thenReturn(resp);

            mockMvc.perform(patch("/api/v1/shows/71/ticket-types/5/status")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"isActive\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.ticketTypeId").value(5))
                    .andExpect(jsonPath("$.availableQuantity").value(70))
                    .andExpect(jsonPath("$.isActive").value(false));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @DisplayName("GET /api/v1/shows/{showId}/ticket-types returns 400 for non-numeric showId")
    void getTicketTypes_nonNumericShowId_returns400() throws Exception {
        mockMvc.perform(get("/api/v1/shows/abc/ticket-types"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'showId'"));
    }
}
