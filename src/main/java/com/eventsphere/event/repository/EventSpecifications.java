package com.eventsphere.event.repository;

import com.eventsphere.event.entity.Event;
import com.eventsphere.show.entity.Show;
import com.eventsphere.venue.entity.Venue;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class EventSpecifications {

    private EventSpecifications() {
    }

    public static Specification<Event> isPublished() {
        return (root, query, cb) -> cb.equal(root.get("status"), Event.EventStatus.PUBLISHED);
    }

    public static Specification<Event> hasActiveCategory() {
        return (root, query, cb) -> cb.isTrue(root.get("category").get("active"));
    }

    public static Specification<Event> hasCategoryId(Long categoryId) {
        return (root, query, cb) -> cb.equal(root.get("category").get("categoryId"), categoryId);
    }

    public static Specification<Event> hasKeyword(String keyword) {
        String normalized = keyword.trim().toLowerCase(Locale.ROOT);
        String escaped = normalized
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        String pattern = "%" + escaped + "%";

        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), pattern, '\\'),
                cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern, '\\')
        );
    }

    public static Specification<Event> hasQualifyingShow(String city, Instant from, Instant to, boolean upcomingOnly, Instant now) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<Show> showRoot = subquery.from(Show.class);

            List<Predicate> showPredicates = new ArrayList<>();
            showPredicates.add(cb.equal(showRoot.get("event"), root));
            showPredicates.add(cb.equal(showRoot.get("status"), Show.ShowStatus.SCHEDULED));

            if (city != null && !city.isBlank()) {
                Join<Show, Venue> venueJoin = showRoot.join("venue");
                showPredicates.add(cb.equal(cb.lower(venueJoin.get("city")), city.trim().toLowerCase(Locale.ROOT)));
            }

            if (from != null) {
                showPredicates.add(cb.greaterThanOrEqualTo(showRoot.get("startsAt"), from));
            }

            if (to != null) {
                showPredicates.add(cb.lessThan(showRoot.get("startsAt"), to));
            }

            if (upcomingOnly) {
                showPredicates.add(cb.greaterThan(showRoot.get("startsAt"), now));
            }

            subquery.select(cb.literal(1L)).where(showPredicates.toArray(Predicate[]::new));
            return cb.exists(subquery);
        };
    }

    public static Specification<Event> buildDiscoverySpecification(
            String keyword,
            Long categoryId,
            String city,
            Instant from,
            Instant to,
            boolean upcomingOnly,
            Instant now) {

        Specification<Event> spec = isPublished().and(hasActiveCategory());

        if (keyword != null && !keyword.isBlank()) {
            spec = spec.and(hasKeyword(keyword));
        }

        if (categoryId != null) {
            spec = spec.and(hasCategoryId(categoryId));
        }

        boolean hasShowFilter = (city != null && !city.isBlank())
                || from != null
                || to != null
                || upcomingOnly;

        if (hasShowFilter) {
            spec = spec.and(hasQualifyingShow(city, from, to, upcomingOnly, now));
        }

        return spec;
    }
}
