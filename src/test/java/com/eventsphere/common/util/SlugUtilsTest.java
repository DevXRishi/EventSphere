package com.eventsphere.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlugUtilsTest {

    @Test
    @DisplayName("Converts basic text to lowercase hyphenated slug")
    void testBasicSlug() {
        assertEquals("tech-innovation-summit-2026", SlugUtils.toSlug("Tech Innovation Summit 2026"));
    }

    @Test
    @DisplayName("Strips special characters and collapses multiple hyphens")
    void testSpecialCharacters() {
        assertEquals("rock-roll-live-wembley-2026", SlugUtils.toSlug("Rock & Roll! Live @ Wembley: 2026"));
    }

    @Test
    @DisplayName("Handles leading, trailing whitespace and hyphens")
    void testWhitespaceAndHyphens() {
        assertEquals("indie-film-festival", SlugUtils.toSlug("  --- Indie Film Festival ---  "));
    }

    @Test
    @DisplayName("Returns fallback slug for null or blank input")
    void testFallbackForEmpty() {
        assertEquals("event", SlugUtils.toSlug(null));
        assertEquals("event", SlugUtils.toSlug(""));
        assertEquals("event", SlugUtils.toSlug("   "));
        assertEquals("event", SlugUtils.toSlug("!@#$%^&*()"));
    }

    @Test
    @DisplayName("Clips excessively long slugs to maximum 180 chars")
    void testLengthClamping() {
        String longTitle = "a".repeat(250);
        String slug = SlugUtils.toSlug(longTitle);
        assertTrue(slug.length() <= 180);
        assertFalse(slug.endsWith("-"));
    }
}
