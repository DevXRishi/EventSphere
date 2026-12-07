package com.eventsphere.event.service;

import com.eventsphere.common.exception.BadRequestException;
import com.eventsphere.common.response.PagedResponse;
import com.eventsphere.event.dto.EventSummaryResponse;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.entity.Event;
import com.eventsphere.event.repository.CategoryRepository;
import com.eventsphere.event.repository.EventRepository;
import com.eventsphere.event.repository.EventSpecifications;
import com.eventsphere.show.entity.Show;
import com.eventsphere.show.repository.ShowRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class EventDiscoveryService {

    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 12;
    public static final int MAX_SIZE = 100;
    public static final String DEFAULT_SORT_BY = "publishedAt";
    public static final String DEFAULT_SORT_DIR = "DESC";

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("publishedAt", "title", "createdAt");

    private final EventRepository eventRepository;
    private final CategoryRepository categoryRepository;
    private final ShowRepository showRepository;
    private final Clock clock;

    public EventDiscoveryService(EventRepository eventRepository,
                                 CategoryRepository categoryRepository,
                                 ShowRepository showRepository,
                                 Clock clock) {
        this.eventRepository = eventRepository;
        this.categoryRepository = categoryRepository;
        this.showRepository = showRepository;
        this.clock = clock;
    }

    public PagedResponse<EventSummaryResponse> discoverEvents(
            String q,
            Long categoryId,
            String city,
            Instant from,
            Instant to,
            Boolean upcomingOnly,
            Integer page,
            Integer size,
            String sortBy,
            String sortDir) {

        int resolvedPage = page != null ? page : DEFAULT_PAGE;
        int resolvedSize = size != null ? size : DEFAULT_SIZE;
        validatePagination(resolvedPage, resolvedSize);

        String resolvedSortBy = (sortBy != null && !sortBy.isBlank()) ? sortBy.trim() : DEFAULT_SORT_BY;
        String resolvedSortDir = (sortDir != null && !sortDir.isBlank()) ? sortDir.trim() : DEFAULT_SORT_DIR;
        Sort sort = buildValidatedSort(resolvedSortBy, resolvedSortDir);

        validateDateRange(from, to);
        validateCategoryIfPresent(categoryId);

        boolean effectiveUpcomingOnly = Boolean.TRUE.equals(upcomingOnly);
        Instant now = clock.instant();
        Pageable pageable = PageRequest.of(resolvedPage, resolvedSize, sort);

        Specification<Event> spec = EventSpecifications.buildDiscoverySpecification(
                q, categoryId, city, from, to, effectiveUpcomingOnly, now);

        Page<Event> eventPage = eventRepository.findAll(spec, pageable);
        if (eventPage.isEmpty()) {
            return PagedResponse.from(eventPage.map(e -> EventSummaryResponse.fromEntity(e, null, List.of())));
        }

        List<Long> eventIds = eventPage.getContent().stream()
                .map(Event::getEventId)
                .toList();

        Map<Long, Instant> nextShowMap = showRepository
                .findNextShowAtByEventIds(eventIds, Show.ShowStatus.SCHEDULED, now)
                .stream()
                .collect(Collectors.toMap(
                        ShowRepository.EventNextShowProjection::getEventId,
                        ShowRepository.EventNextShowProjection::getNextShowAt
                ));

        Map<Long, Map<String, String>> citiesByEventId = new LinkedHashMap<>();
        for (ShowRepository.EventCityProjection row :
                showRepository.findDistinctCitiesByEventIds(eventIds, Show.ShowStatus.SCHEDULED)) {
            if (row.getCity() != null && !row.getCity().isBlank()) {
                citiesByEventId
                        .computeIfAbsent(row.getEventId(), ignored -> new LinkedHashMap<>())
                        .putIfAbsent(row.getCity().trim().toLowerCase(Locale.ROOT), row.getCity().trim());
            }
        }

        Page<EventSummaryResponse> mappedPage = eventPage.map(event -> {
            Instant nextShowAt = nextShowMap.get(event.getEventId());
            Map<String, String> distinctCityMap = citiesByEventId.get(event.getEventId());
            List<String> cities = distinctCityMap != null ? new ArrayList<>(distinctCityMap.values()) : List.of();
            return EventSummaryResponse.fromEntity(event, nextShowAt, cities);
        });

        return PagedResponse.from(mappedPage);
    }

    private void validatePagination(int page, int size) {
        if (page < 0) {
            throw new BadRequestException("Page index must be zero or greater");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_SIZE);
        }
    }

    private Sort buildValidatedSort(String sortBy, String sortDir) {
        if (!ALLOWED_SORT_FIELDS.contains(sortBy)) {
            throw new BadRequestException("Unsupported sort field '" + sortBy + "'. Allowed fields: publishedAt, title, createdAt");
        }

        Sort.Direction direction;
        if ("ASC".equalsIgnoreCase(sortDir)) {
            direction = Sort.Direction.ASC;
        } else if ("DESC".equalsIgnoreCase(sortDir)) {
            direction = Sort.Direction.DESC;
        } else {
            throw new BadRequestException("Invalid sort direction '" + sortDir + "'. Allowed values: ASC, DESC");
        }

        return Sort.by(
                new Sort.Order(direction, sortBy),
                Sort.Order.desc("eventId")
        );
    }

    private void validateDateRange(Instant from, Instant to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new BadRequestException("Filter 'from' timestamp must be strictly before 'to' timestamp");
        }
    }

    private void validateCategoryIfPresent(Long categoryId) {
        if (categoryId == null) {
            return;
        }
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new BadRequestException("Category not found with id: " + categoryId));
        if (!category.isActive()) {
            throw new BadRequestException("Category is inactive and unavailable for discovery: " + categoryId);
        }
    }
}
