package com.eventsphere.common.exception;

import com.eventsphere.auth.security.CustomUserDetailsService;
import com.eventsphere.auth.security.JwtService;
import com.eventsphere.event.controller.CategoryController;
import com.eventsphere.event.controller.EventController;
import com.eventsphere.event.dto.CreateCategoryRequest;
import com.eventsphere.event.dto.CreateEventRequest;
import com.eventsphere.event.service.CategoryService;
import com.eventsphere.event.service.EventDiscoveryService;
import com.eventsphere.event.service.EventService;
import com.eventsphere.show.controller.ShowController;
import com.eventsphere.show.dto.CreateShowRequest;
import com.eventsphere.show.service.ShowService;
import com.eventsphere.venue.controller.VenueController;
import com.eventsphere.venue.dto.CreateVenueRequest;
import com.eventsphere.venue.service.VenueService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        CategoryController.class,
        VenueController.class,
        EventController.class,
        ShowController.class
})
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class Phase3ControllerWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private CategoryService categoryService;

    @MockBean
    private VenueService venueService;

    @MockBean
    private EventService eventService;

    @MockBean
    private EventDiscoveryService eventDiscoveryService;

    @MockBean
    private ShowService showService;

    @MockBean
    private JwtService jwtService;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    @DisplayName("POST /api/v1/categories returns 400 Bad Request with field errors for blank name")
    void createCategory_invalidPayload_returns400() throws Exception {
        CreateCategoryRequest invalid = new CreateCategoryRequest("   ", "desc");

        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.categoryName").exists());
    }

    @Test
    @DisplayName("POST /api/v1/venues returns 400 Bad Request with field errors for invalid capacity and blank fields")
    void createVenue_invalidPayload_returns400() throws Exception {
        CreateVenueRequest invalid = new CreateVenueRequest("", "", "City", null, "Country", "", 0);

        mockMvc.perform(post("/api/v1/venues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.venueName").exists())
                .andExpect(jsonPath("$.validationErrors.addressLine").exists())
                .andExpect(jsonPath("$.validationErrors.postalCode").exists())
                .andExpect(jsonPath("$.validationErrors.capacity").exists());
    }

    @Test
    @DisplayName("POST /api/v1/events returns 400 Bad Request when categoryId or title is missing")
    void createEvent_invalidPayload_returns400() throws Exception {
        CreateEventRequest invalid = new CreateEventRequest(null, " ", "Desc", null);

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.categoryId").exists())
                .andExpect(jsonPath("$.validationErrors.title").exists());
    }

    @Test
    @DisplayName("POST /api/v1/events/{eventId}/shows returns 400 Bad Request when required fields are null")
    void createShow_invalidPayload_returns400() throws Exception {
        CreateShowRequest invalid = new CreateShowRequest(null, null, null);

        mockMvc.perform(post("/api/v1/events/1/shows")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.venueId").exists())
                .andExpect(jsonPath("$.validationErrors.startsAt").exists())
                .andExpect(jsonPath("$.validationErrors.endsAt").exists());
    }

    @Test
    @DisplayName("GET /api/v1/venues/{venueId} returns 404 Not Found when ResourceNotFoundException thrown")
    void getVenue_notFound_returns404() throws Exception {
        when(venueService.getVenueById(999L))
                .thenThrow(new ResourceNotFoundException("Venue not found with id: 999"));

        mockMvc.perform(get("/api/v1/venues/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Venue not found with id: 999"));
    }

    @Test
    @DisplayName("DataIntegrityViolationException maps to sanitized 409 Conflict without leaking SQL constraint names")
    void dataIntegrityViolation_mapsToSafe409() throws Exception {
        when(categoryService.createCategory(any(CreateCategoryRequest.class)))
                .thenThrow(new DataIntegrityViolationException("ERROR: duplicate key value violates unique constraint \"categories_category_name_key\""));

        CreateCategoryRequest valid = new CreateCategoryRequest("Jazz", "Jazz concerts");

        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(valid)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Request conflicts with an existing resource or constraint"));
    }

    @Test
    @DisplayName("GET /api/v1/events returns 400 Bad Request for malformed query parameter type")
    void discoverEvents_malformedTimestampOrCategoryId_returns400() throws Exception {
        mockMvc.perform(get("/api/v1/events")
                        .param("from", "not-an-iso-timestamp"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'from'"));

        mockMvc.perform(get("/api/v1/events")
                        .param("categoryId", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'categoryId'"));
    }
}
