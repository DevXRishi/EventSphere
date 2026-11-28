package com.eventsphere.auth.security;

import com.eventsphere.common.exception.RateLimitExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginRateLimiterTest {

    private LoginRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = new LoginRateLimiter(true, 3, 60);
    }

    @Test
    @DisplayName("Under limit requests should pass without exception")
    void checkRateLimit_underLimit_passes() {
        rateLimiter.recordFailure("192.168.1.1");
        rateLimiter.recordFailure("192.168.1.1");

        assertDoesNotThrow(() -> rateLimiter.checkRateLimit("192.168.1.1"));
    }

    @Test
    @DisplayName("Exceeding max attempts should throw RateLimitExceededException")
    void checkRateLimit_exceededAttempts_throwsRateLimitExceeded() {
        rateLimiter.recordFailure("192.168.1.2");
        rateLimiter.recordFailure("192.168.1.2");
        rateLimiter.recordFailure("192.168.1.2");

        RateLimitExceededException ex = assertThrows(
                RateLimitExceededException.class,
                () -> rateLimiter.checkRateLimit("192.168.1.2")
        );

        assertTrue(ex.getRetryAfterSeconds() > 0);
        assertTrue(ex.getMessage().contains("Too many failed login attempts"));
    }

    @Test
    @DisplayName("Successful login should reset the failure counter")
    void recordSuccess_resetsCounter() {
        rateLimiter.recordFailure("192.168.1.3");
        rateLimiter.recordFailure("192.168.1.3");

        rateLimiter.recordSuccess("192.168.1.3");

        assertDoesNotThrow(() -> rateLimiter.checkRateLimit("192.168.1.3"));
    }

    @Test
    @DisplayName("Disabled rate limiter should never block")
    void disabledRateLimiter_neverBlocks() {
        LoginRateLimiter disabledLimiter = new LoginRateLimiter(false, 1, 60);
        disabledLimiter.recordFailure("192.168.1.4");
        disabledLimiter.recordFailure("192.168.1.4");

        assertDoesNotThrow(() -> disabledLimiter.checkRateLimit("192.168.1.4"));
    }
}
