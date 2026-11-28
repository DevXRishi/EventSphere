package com.eventsphere.auth.security;

import com.eventsphere.common.exception.RateLimitExceededException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class LoginRateLimiter {

    private final boolean enabled;
    private final int maxAttempts;
    private final long windowDurationSeconds;
    private final ConcurrentHashMap<String, AttemptTracker> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(
            @Value("${eventsphere.security.rate-limit.enabled:true}") boolean enabled,
            @Value("${eventsphere.security.rate-limit.max-attempts:5}") int maxAttempts,
            @Value("${eventsphere.security.rate-limit.window-duration-seconds:900}") long windowDurationSeconds) {
        this.enabled = enabled;
        this.maxAttempts = maxAttempts;
        this.windowDurationSeconds = windowDurationSeconds;
    }

    public void checkRateLimit(String key) {
        if (!enabled || key == null || key.isBlank()) {
            return;
        }

        AttemptTracker tracker = attempts.get(key);
        if (tracker == null) {
            return;
        }

        Instant now = Instant.now();
        Instant blockedUntil = tracker.getBlockedUntil();
        if (blockedUntil != null) {
            if (now.isBefore(blockedUntil)) {
                long retryAfter = Math.max(1, Duration.between(now, blockedUntil).toSeconds());
                throw new RateLimitExceededException(
                        "Too many failed login attempts. Please try again in " + retryAfter + " second(s).",
                        retryAfter
                );
            } else {
                attempts.remove(key);
                return;
            }
        }

        if (Duration.between(tracker.getFirstFailureTime(), now).toSeconds() > windowDurationSeconds) {
            attempts.remove(key);
        }
    }

    public void recordFailure(String key) {
        if (!enabled || key == null || key.isBlank()) {
            return;
        }

        cleanUpIfOversized();

        Instant now = Instant.now();
        attempts.compute(key, (k, existing) -> {
            if (existing == null || Duration.between(existing.getFirstFailureTime(), now).toSeconds() > windowDurationSeconds) {
                AttemptTracker tracker = new AttemptTracker(now);
                tracker.increment();
                return tracker;
            }

            int count = existing.increment();
            if (count >= maxAttempts) {
                existing.setBlockedUntil(now.plusSeconds(windowDurationSeconds));
            }
            return existing;
        });
    }

    public void recordSuccess(String key) {
        if (key != null) {
            attempts.remove(key);
        }
    }

    public void resetAll() {
        attempts.clear();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public long getWindowDurationSeconds() {
        return windowDurationSeconds;
    }

    private void cleanUpIfOversized() {
        if (attempts.size() > 5000) {
            Instant now = Instant.now();
            attempts.entrySet().removeIf(entry -> {
                AttemptTracker t = entry.getValue();
                return t.getBlockedUntil() != null && now.isAfter(t.getBlockedUntil())
                        || Duration.between(t.getFirstFailureTime(), now).toSeconds() > windowDurationSeconds;
            });
        }
    }

    private static class AttemptTracker {
        private final AtomicInteger failureCount = new AtomicInteger(0);
        private final Instant firstFailureTime;
        private volatile Instant blockedUntil;

        public AttemptTracker(Instant firstFailureTime) {
            this.firstFailureTime = firstFailureTime;
        }

        public int increment() {
            return failureCount.incrementAndGet();
        }

        public Instant getFirstFailureTime() {
            return firstFailureTime;
        }

        public Instant getBlockedUntil() {
            return blockedUntil;
        }

        public void setBlockedUntil(Instant blockedUntil) {
            this.blockedUntil = blockedUntil;
        }
    }
}
