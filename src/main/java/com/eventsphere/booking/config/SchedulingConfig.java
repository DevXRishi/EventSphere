package com.eventsphere.booking.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "eventsphere.booking.expiration.enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class SchedulingConfig {
}
